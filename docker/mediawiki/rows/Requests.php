<?php
use MediaWiki\MediaWikiServices;
use MediaWiki\Title\Title;
use Wikimedia\Rdbms\DBError;
use Wikimedia\Rdbms\IDatabase;

/** The made-up rows of one scenario in the database, changed and put back. */
class Database {
	/** Ids that the installed wiki does not reach: the made-up rows have them. */
	private const FIRST = 777001;
	/** @var array<string,string> the tables with rows of the wiki's own, and the column that tells them apart */
	private const SHARED = [ 'user' => 'user_id', 'actor' => 'actor_id', 'page' => 'page_id', 'comment' => 'comment_id',
		'revision' => 'rev_id', 'content' => 'content_id', 'user_groups' => 'ug_user' ];

	/** @var array<string,list<int>> SQLite's number of each row */
	private array $numbers = [];
	/** @var array<string,true> the tables that a scenario has filled */
	private static array $filled = [ 'logging' => true, 'recentchanges' => true ];

	/** @param array<string,list<array<string,mixed>>> $rows */
	public function __construct( private readonly array $rows, private readonly Schema $schema ) {
		foreach ( array_keys( self::$filled + $rows ) as $table ) {
			$shared = self::SHARED[$table] ?? null;
			$this->query( "DELETE FROM $table" . ( $shared === null ? '' : " WHERE $shared >= " . self::FIRST ) );
			self::$filled[$table] = true;
		}
		foreach ( $rows as $table => $inTable ) {
			foreach ( $inTable as $i => $row ) {
				$this->insert( $table, $i, $row );
			}
		}
	}

	/** Forgets what MediaWiki keeps between requests. */
	public static function fresh(): void {
		MediaWikiServices::resetGlobalInstance( null, 'quick' );
		Title::clearCaches();
		self::connection()->query( 'PRAGMA synchronous=OFF', __METHOD__ );
	}

	private static function connection(): IDatabase {
		return MediaWikiServices::getInstance()->getConnectionProvider()->getPrimaryDatabase();
	}

	private function query( string $sql ): mixed {
		return self::connection()->query( $sql, __METHOD__ );
	}

	private function insert( string $table, int $i, array $row ): void {
		self::connection()->newInsertQueryBuilder()->insertInto( $table )->row( $row )->caller( __METHOD__ )->execute();
		$this->numbers[$table][$i] = (int)$this->query( 'SELECT last_insert_rowid() AS n' )->fetchObject()->n;
	}

	/** Applies the changes; false when the schema refuses them.
	 * @param list<Change> $changes */
	public function change( array $changes ): bool {
		try {
			foreach ( $changes as $c ) {
				$value = $c->value === null ? 'NULL' : self::connection()->addQuotes( $c->value );
				$this->query( "UPDATE {$c->table} SET {$c->column} = $value WHERE rowid = {$this->numbers[$c->table][$c->row]}" );
				if ( $this->schema->isKey( $c->name() ) ) { // SQLite's number of the row is its id
					$this->numbers[$c->table][$c->row] = (int)$c->value;
				}
			}
			return true;
		} catch ( DBError ) {
			return false;
		}
	}

	/** Puts the scenario's rows back where the changes were.
	 * @param list<Change> $changes */
	public function restore( array $changes ): void {
		$done = [];
		foreach ( $changes as $c ) {
			if ( !isset( $done["{$c->table} {$c->row}"] ) ) {
				$done["{$c->table} {$c->row}"] = true;
				$this->query( "DELETE FROM {$c->table} WHERE rowid = {$this->numbers[$c->table][$c->row]}" );
				$this->insert( $c->table, $c->row, $this->rows[$c->table][$c->row] );
			}
		}
	}
}

/** One column of one row with another value. */
class Change {
	public function __construct(
		public readonly string $table, public readonly int $row, public readonly string $column, public readonly mixed $value
	) {
	}

	public function name(): string {
		return "{$this->table}.{$this->column}";
	}

	public function sameCell( Change $other ): bool {
		return [ $this->table, $this->row, $this->column ] === [ $other->table, $other->row, $other->column ];
	}
}

/** Real requests, on rows in the database: each column of each row that a scenario joins changed to
 * every value of its type, then pairs of the changes that the answer shows. */
class Requests extends Rows {
	/** Of the sixteen combinations of hidden parts, those that pairs are made with. */
	private const PAIRED_BITS = [ 1, 2, 4, 7, 15 ];

	/** @var array<string,array<string,true>> path => the parameters, as JSON, of the scenarios that have it */
	public array $with = [];
	private int $requests = 0;
	private int $alone = 0;
	private int $pairs = 0;

	/** @param list<Change> $changes */
	private static function changed( array $rows, array $changes ): array {
		foreach ( $changes as $c ) {
			$rows[$c->table][$c->row][$c->column] = $c->value;
		}
		return $rows;
	}

	/** The columns of the first row of each table, but of the given one in its table. */
	private static function cells( array $rows, string $table = '', int $row = 0 ): Cells {
		$cells = isset( $rows[$table][$row] ) ? $rows[$table][$row] : [];
		foreach ( $rows as $inTable ) {
			$cells += $inTable[0];
		}
		return new Cells( $cells );
	}

	/** @param list<Change> $changes */
	private function why( array $rows, array $changes ): ?string {
		$rows = self::changed( $rows, $changes );
		foreach ( $changes as $c ) {
			$why = $this->impossible->why( self::cells( $rows, $c->table, $c->row ) );
			if ( $why !== null ) {
				return $why;
			}
		}
		return null;
	}

	/** The row that the module answers with, null for none.
	 * @param list<Change> $changes */
	private function ask( array $scenario, array $changes, ?array $props = null ): ?Answer {
		Database::fresh();
		$this->requests++;
		$params = ( $scenario['params'] )( self::cells( self::changed( $scenario['rows'], $changes ) ) );
		try {
			$answer = $this->module->api->ask(
				$this->module->params( $props, $params + [ "{$this->module->prefix}limit" => 5 ] ) );
		} catch ( ApiError $e ) {
			if ( $props === null && $this->why( $scenario['rows'], $changes ) === null ) {
				Tally::count( $this->errors, $e->getMessage() );
			}
			return null;
		}
		$row = $answer->query->{$this->module->name}[0] ?? null;
		return $row === null ? null : $this->answer( $row );
	}

	/** @param ?string $why the reason why the row is impossible */
	private function count( array $scenario, Answer $answer, ?string $why ): void {
		$this->tally->add( $answer, $why );
		if ( $why === null ) {
			foreach ( $answer->paths() as $path ) {
				$this->with[$path][json_encode( $scenario['with'] ?? [] )] = true;
			}
		}
	}

	/** @return list<Change> every column of every row with every other value */
	private function changes( array $rows ): array {
		$changes = [];
		foreach ( $rows as $table => $inTable ) {
			foreach ( $inTable as $i => $row ) {
				foreach ( $row as $column => $cell ) {
					foreach ( $this->schema->changes( "$table.$column", $cell ) as $value ) {
						$changes[] = new Change( $table, $i, $column, $value );
					}
				}
			}
		}
		return $changes;
	}

	private static function inPairs( Change $c ): bool {
		return !preg_match( '/^(log|rc|rev)_deleted$/', $c->column ) || in_array( $c->value, self::PAIRED_BITS, true );
	}

	public function explore(): void {
		foreach ( $this->given['scenarios'] as $name => $scenario ) {
			$rows = $scenario['rows'];
			$database = new Database( $rows, $this->schema );
			$base = $this->ask( $scenario, [] );
			if ( $base === null ) {
				$this->faults["no row in the scenario `$name`"] = true;
				continue;
			}
			$why = $this->impossible->why( self::cells( $rows ) );
			if ( $why !== null ) {
				$this->faults["the rows of the scenario `$name` are impossible: $why"] = true;
			}
			$this->count( $scenario, $base, null );
			$this->origins->compare( $base, $rows );
			$shown = [];
			foreach ( $this->changes( $rows ) as $change ) {
				if ( $database->change( [ $change ] ) ) {
					$this->alone++;
					$answer = $this->ask( $scenario, [ $change ] );
					if ( $answer !== null ) {
						$this->count( $scenario, $answer, $this->why( $rows, [ $change ] ) );
						$this->origins->differ( $change->name(), $base, $answer );
					} else {
						$this->origins->loses[$change->name()] = true;
					}
					if ( $answer?->text( '' ) !== $base->text( '' ) ) {
						$shown[] = $change;
					}
				}
				$database->restore( [ $change ] );
			}
			foreach ( Parts::ofSize( array_filter( $shown, self::inPairs( ... ) ), 2 ) as $pair ) {
				if ( $pair[0]->sameCell( $pair[1] ) ) {
					continue;
				}
				if ( $database->change( $pair ) ) {
					$this->pairs++;
					$answer = $this->ask( $scenario, $pair );
					if ( $answer !== null ) {
						$this->count( $scenario, $answer, $this->why( $rows, $pair ) );
					}
				}
				$database->restore( $pair );
			}
		}
	}

	public function done(): string {
		return "$this->requests requests"
			. ( $this->alone > 0 ? ", with $this->alone changes alone and $this->pairs in pairs" : '' );
	}

	/** Its rows are not drawn, so the seed changes nothing. */
	public function sample( int $seed ): iterable {
		foreach ( $this->given['scenarios'] as $scenario ) {
			$database = new Database( $scenario['rows'], $this->schema );
			$base = $this->ask( $scenario, [] );
			yield fn ( ?array $props ): ?Answer => $this->ask( $scenario, [], $props );
			foreach ( $this->changes( $scenario['rows'] ) as $change ) {
				if ( $this->why( $scenario['rows'], [ $change ] ) === null && $database->change( [ $change ] ) ) {
					$answer = $this->ask( $scenario, [ $change ] );
					if ( $answer !== null && $answer->text( '' ) !== $base?->text( '' ) ) {
						yield fn ( ?array $props ): ?Answer =>
							$props === null ? $answer : $this->ask( $scenario, [ $change ], $props );
					}
				}
				$database->restore( [ $change ] );
			}
		}
	}
}
