<?php
/** One way to put made-up rows through a module, for one reader. */
abstract class Rows {
	/** Where the random numbers begin, so that two runs give the same: for the facts, and for a check,
	 * which then tries them on other rows. */
	public const FACTS = 20270102;
	public const CHECK = 20270103;

	public readonly Tally $tally;
	public readonly Origins $origins;
	/** @var array<string,int> what MediaWiki answered with an error on possible rows */
	public array $errors = [];
	/** @var string[] what is wrong with the tool's own rows; the run fails */
	public array $faults = [];
	protected readonly Impossible $impossible;

	/** @param array $given what `modules/{module}.php` returns */
	public function __construct(
		protected readonly ListModule $module, protected readonly array $given,
		protected readonly Schema $schema, string $reader
	) {
		$this->tally = new Tally;
		$this->origins = new Origins;
		$this->impossible = new Impossible( $given['never'], $reader );
	}

	protected function answer( object $row ): Answer {
		return new Answer( $row, $this->given['opaque'] ?? [] );
	}

	/** Every row, each column changed by itself, and pairs of changes: fills the counts. */
	abstract public function explore(): void;

	/** Possible rows one after another, each as a function from prop values (null: all) to the answer.
	 * It holds only until the next one is asked for.
	 * @return iterable<callable(?array):?Answer> */
	abstract public function sample( int $seed ): iterable;

	/** What was run, for the person who started it. */
	abstract public function done(): string;
}

/** Rows given to the method that makes one row of the answer. It reaches every combination of values,
 * those that no query joins too. */
class GivenRows extends Rows {
	private const RANDOM = 1500;
	/** Base rows on which every pair of values is tried. */
	private const PAIRED = 12;
	private const SAMPLE = 600;
	private const TRIES = 20000;

	/** @var array<string,list<mixed>> every value of each column of the row */
	private readonly array $values;
	/** @var array<string,string> the column's name in its table, by that in the row */
	private readonly array $names;
	/** @var array<string,RowMethod> by prop values */
	private array $methods = [];
	private int $rows = 0;

	public function __construct( ListModule $module, array $given, Schema $schema, string $reader ) {
		parent::__construct( $module, $given, $schema, $reader );
		$values = $names = [];
		foreach ( $given['columns'] as $name => $column ) {
			$column = is_array( $column ) ? $column : [ 'from' => $column ];
			$names[$name] = $name;
			if ( isset( $column['from'] ) ) {
				[ $table, $inTable ] = explode( '.', $column['from'] );
				$names[$name] = $inTable;
				$column['values'] ??= $schema->all( $column['from'], MadeUp::row( $table )[$inTable] );
			}
			// A left join that finds nothing.
			$joined = ( $column['joined'] ?? false ) && !in_array( null, $column['values'], true );
			$values[$name] = [ ...( $joined ? [ null ] : [] ), ...$column['values'] ];
		}
		$this->values = $values;
		$this->names = $names;
	}

	private function method( ?array $props ): RowMethod {
		return $this->methods[json_encode( $props )] ??=
			new RowMethod( $this->module, $this->given['rowMethod'], $props, $this->given['params'] ?? [] );
	}

	/** @param array<string,int> $row the index of the value of each column
	 * @param bool $texts numbers as texts, as MySQL gives them, or as they are, as SQLite does */
	private function ask( array $row, ?array $props = null, bool $texts = true ): ?Answer {
		$this->rows++;
		$cells = [];
		foreach ( $row as $name => $i ) {
			$value = $this->values[$name][$i];
			$cells[$name] = $texts && is_int( $value ) ? (string)$value : $value;
		}
		$method = $this->method( $props );
		( $this->given['prepare'] )( $method, (object)$cells );
		try {
			return $this->answer( $method->row( (object)$cells ) );
		} catch ( Throwable $e ) {
			if ( $this->why( $row ) === null ) {
				Tally::count( $this->errors, Api::text( $e ) );
			}
			return null;
		}
	}

	private function cells( array $row ): Cells {
		$cells = [];
		foreach ( $row as $name => $i ) {
			$cells[$this->names[$name]] = $this->values[$name][$i];
		}
		return new Cells( $cells );
	}

	private function why( array $row ): ?string {
		return $this->impossible->why( $this->cells( $row ) );
	}

	private function count( array $row ): void {
		$answer = $this->ask( $row );
		if ( $answer !== null ) {
			$this->tally->add( $answer, $this->why( $row ) );
		}
	}

	private function random(): array {
		return array_map( static fn ( $values ) => mt_rand( 0, count( $values ) - 1 ), $this->values );
	}

	/** A random row, a few of its columns drawn again until MediaWiki writes it: a draw that breaks more
	 * rules is not taken. */
	private function possible(): array {
		$row = $this->random();
		$reasons = $this->impossible->all( $this->cells( $row ) );
		for ( $try = 0; $reasons !== []; $try++ ) {
			if ( $try === self::TRIES ) {
				throw new RuntimeException( "no possible row of {$this->module->name}: $reasons[0]" );
			}
			$other = $row;
			foreach ( $this->random() as $name => $i ) {
				if ( mt_rand( 0, 3 ) === 0 ) {
					$other[$name] = $i;
				}
			}
			$broken = $this->impossible->all( $this->cells( $other ) );
			if ( count( $broken ) <= count( $reasons ) ) {
				[ $row, $reasons ] = [ $other, $broken ];
			}
		}
		return $row;
	}

	public function explore(): void {
		mt_srand( self::FACTS );
		$bases = [];
		for ( $n = 0; $n < self::RANDOM; $n++ ) {
			$row = $n % 2 === 0 ? $this->possible() : $this->random();
			if ( $n < self::PAIRED ) {
				$bases[] = $row;
			}
			$this->count( $row );
			foreach ( $this->values as $name => $values ) {
				foreach ( array_keys( $values ) as $i ) {
					if ( $i !== $row[$name] ) {
						$this->count( [ $name => $i ] + $row );
					}
				}
			}
		}
		$columns = array_keys( $this->values );
		foreach ( $bases as $base ) {
			foreach ( Parts::ofSize( $columns, 2 ) as [ $a, $b ] ) {
				foreach ( array_keys( $this->values[$a] ) as $i ) {
					foreach ( array_keys( $this->values[$b] ) as $j ) {
						$this->count( [ $a => $i, $b => $j ] + $base );
					}
				}
			}
		}
		$this->compareTypes();
	}

	public function done(): string {
		return "$this->rows rows";
	}

	/** The answer is the same for the numbers of SQLite and the texts of MySQL. */
	private function compareTypes(): void {
		for ( $n = 0; $n < self::SAMPLE; $n++ ) {
			$row = $this->possible();
			[ $texts, $numbers ] = [ $this->ask( $row ), $this->ask( $row, null, false ) ];
			foreach ( array_unique( [ ...( $texts?->keys() ?? [] ), ...( $numbers?->keys() ?? [] ) ] ) as $key ) {
				if ( $texts?->text( $key ) !== $numbers?->text( $key ) ) {
					$this->faults["$key: another answer for numbers than for texts"] = true;
				}
			}
		}
	}

	public function sample( int $seed ): iterable {
		mt_srand( $seed );
		for ( $n = 0; $n < self::SAMPLE; $n++ ) {
			$row = $this->possible();
			yield fn ( ?array $props ): ?Answer => $this->ask( $row, $props );
		}
	}
}
