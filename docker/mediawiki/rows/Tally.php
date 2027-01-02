<?php
/** What was seen of each path of an answer, over many rows: counts only, never a value. */
class Tally {
	/** @var array{possible:int,impossible:array<string,int>} */
	public array $rows = [ 'possible' => 0, 'impossible' => [] ];
	/** @var array<string,array<string,array<string,int>>> path => possible|impossible => state => count */
	public array $states = [];
	/** @var array<string,array<string,int>> path => JSON type => count, in possible rows */
	public array $types = [];
	/** @var array<string,array<string,int>> path => possible|impossible => how often it was an object */
	public array $objects = [];

	/** @param ?string $impossible why no code of MediaWiki writes the row */
	public function add( Answer $answer, ?string $impossible ): void {
		if ( $impossible === null ) {
			$this->rows['possible']++;
		} else {
			self::count( $this->rows['impossible'], $impossible );
		}
		$side = $impossible === null ? 'possible' : 'impossible';
		foreach ( $answer->at as $path => $values ) {
			foreach ( $values as $value ) {
				$this->states[$path][$side] ??= [];
				self::count( $this->states[$path][$side], Answer::stateOf( $value ) );
				if ( is_object( $value ) ) {
					$this->objects[$path] ??= [];
					self::count( $this->objects[$path], $side );
				}
				$type = Answer::typeOf( $value );
				if ( $type !== null && $impossible === null ) {
					$this->types[$path] ??= [];
					self::count( $this->types[$path], $type );
				}
			}
		}
	}

	public static function count( array &$counts, string $what, int $by = 1 ): void {
		$counts[$what] = ( $counts[$what] ?? 0 ) + $by;
	}

	/** How often the path was not there though what holds it was. */
	public static function missing( array $tally, string $path, string $side ): int {
		if ( str_ends_with( $path, '[]' ) ) {
			return 0;
		}
		return ( $tally['objects'][Answer::parentOf( $path )][$side] ?? 0 )
			- array_sum( $tally['states'][$path][$side] ?? [] );
	}
}

/** Which columns of the database a path of the answer comes from. */
class Origins {
	/** @var array<string,array<string,true>> path => the columns with its value in them */
	public array $shows = [];
	/** @var array<string,array<string,true>> path => the columns with its value inside a longer text */
	public array $holds = [];
	/** @var array<string,array<string,true>> path => the columns whose change alone changes the value */
	public array $value = [];
	/** @var array<string,array<string,true>> path => the columns whose change alone brings it or takes it away */
	public array $presence = [];

	/** @var array<string,true> the columns whose change alone leaves no row, as an id that joins two tables */
	public array $loses = [];

	/** @param array<string,list<array<string,mixed>>> $tables the rows that the answer was made from */
	public function compare( Answer $answer, array $tables ): void {
		foreach ( $answer->paths() as $path ) {
			foreach ( $tables as $table => $rows ) {
				foreach ( $rows as $row ) {
					foreach ( $row as $column => $cell ) {
						foreach ( $answer->at[$path] as $value ) {
							if ( Schema::shows( $value, $cell ) ) {
								$this->shows[$path]["$table.$column"] = true;
							} elseif ( Schema::holds( $cell, $value ) ) {
								$this->holds[$path]["$table.$column"] = true;
							}
						}
					}
				}
			}
		}
	}

	/** Two answers whose rows differ in one column. */
	public function differ( string $column, Answer $a, Answer $b ): void {
		foreach ( array_unique( array_merge( $a->paths(), $b->paths() ) ) as $path ) {
			[ $x, $y ] = [ $a->text( $path ), $b->text( $path ) ];
			if ( $x === null || $y === null ) {
				if ( $x !== $y ) {
					$this->presence[$path][$column] = true;
				}
			} elseif ( $x !== $y ) {
				$this->value[$path][$column] = true;
			}
		}
	}

	/** The columns of a path, and the kinds that fit its values. A kind needs a column whose change alone
	 * altered the value or, for an id that joins two tables, took the row away: an equal value proves nothing.
	 * @param array $origins the maps of all runs
	 * @param string[] $types the path's JSON types
	 * @return array{string[],string[]} */
	public static function of( array $origins, string $path, array $types, Schema $schema ): array {
		$get = static fn ( string $which ): array => array_map( 'strval', array_keys( $origins[$which][$path] ?? [] ) );
		$same = $get( 'shows' );
		$from = array_values( array_intersect( $same, $get( 'value' ) ) );
		$inside = array_values( array_intersect( $get( 'holds' ), $get( 'value' ) ) );
		// A boolean has no value to find: it is the column's if it hangs on that one alone.
		$alone = $types === [ 'boolean' ]
			? array_values( array_unique( array_merge( $get( 'value' ), $get( 'presence' ) ) ) ) : [];
		// The text with the value inside has no kind; the column with the same value has.
		// No change alters an id that joins tables: the row goes.
		$joins = array_values( array_intersect( $same, array_keys( $origins['loses'] ?? [] ) ) );
		$columns = match ( true ) {
			$from !== [] => $from,
			$inside !== [] => $inside,
			$joins !== [] => $joins,
			count( $alone ) === 1 => $alone,
			default => []
		};
		$of = match ( true ) {
			$from !== [] => $from,
			$inside !== [] => $same,
			$joins !== [] => $joins,
			default => []
		};
		$kinds = array_unique( array_filter( array_map( $schema->kind( ... ), $of ) ) );
		sort( $columns );
		sort( $kinds );
		return [ $columns, $kinds ];
	}
}
