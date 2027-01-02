<?php
/** What the runs of a module say together: key names, types, states, counts and column names, never a
 * value. */
class Facts {
	private const STATES = [ 'zero', 'empty', 'null', 'false' ];
	private const TYPES = [ 'array', 'boolean', 'float', 'integer', 'object', 'string', 'time' ];

	/** @var string[] what makes the facts unfit to use */
	public array $faults = [];

	/**
	 * @param array<string,array> $runs what each run saw, by `{way} {reader}`
	 * @param array<string,string> $named the errors that the module's file gives a reason for
	 */
	public function __construct( private readonly array $runs, array $named ) {
		foreach ( $runs as $run => $seen ) {
			foreach ( $seen['faults'] as $fault ) {
				$this->faults[] = "$run: $fault";
			}
			foreach ( $seen['errors'] as $error => $times ) {
				if ( !array_filter( array_keys( $named ), static fn ( $text ) => str_contains( $error, $text ) ) ) {
					$this->faults[] = "$run: MediaWiki failed on $times possible rows: $error";
				}
			}
		}
	}

	/** Adds the numbers of the runs, and joins their names. */
	private static function merged( array $maps ): array {
		$out = [];
		foreach ( $maps as $map ) {
			foreach ( $map as $name => $value ) {
				$out[$name] = match ( true ) {
					is_array( $value ) => self::merged( [ $out[$name] ?? [], $value ] ),
					is_int( $value ) => ( $out[$name] ?? 0 ) + $value,
					default => $value
				};
			}
		}
		return $out;
	}

	/** What of the row code ran. A line that no row can reach has its reason in the module's file, and is
	 * counted neither as run nor as not run.
	 * @param array{statements:string[],outcomes:string[]} $points every counter
	 * @param array{statements:array<string,int>,outcomes:array<string,int>} $ran
	 * @param array<string,string> $unreachable reasons by `{file}:{line}` or `{file}:{line} {true|false}`
	 * @return array{array,string[]} the member `coverage`, and the faults */
	public static function coverage( array $points, array $ran, array $unreachable ): array {
		$coverage = $never = $faults = [];
		foreach ( [ 'statements', 'outcomes' ] as $what ) {
			$all = array_diff( array_unique( $points[$what] ), array_keys( $unreachable ) );
			$missed = array_values( array_filter( $all, static fn ( $at ) => !isset( $ran[$what][$at] ) ) );
			$coverage[$what] = [ count( $all ) - count( $missed ), count( $all ) ];
			$never = array_merge( $never, $missed );
		}
		natsort( $never );
		foreach ( array_keys( $unreachable ) as $at ) {
			if ( !in_array( $at, array_merge( $points['statements'], $points['outcomes'] ), true ) ) {
				$faults[] = "$at: the file of the module names it, and it is no statement or outcome that is counted";
			} elseif ( isset( $ran['statements'][$at] ) || isset( $ran['outcomes'][$at] ) ) {
				$faults[] = "$at: it ran, though the file of the module says that no row reaches it";
			}
		}
		return [ $coverage + [ 'never' => array_values( $never ), 'unreachable' => $unreachable ], $faults ];
	}

	/** @param array{statements:string[],outcomes:string[]} $points every counter of the module's row code
	 * @param array<string,string> $unreachable the lines that no row can reach, with the reasons */
	public function of( string $name, array $points, array $unreachable, Schema $schema ): array {
		$tally = self::merged( array_column( $this->runs, 'tally' ) );
		$origins = self::merged( array_column( $this->runs, 'origins' ) );
		$classes = self::merged( array_map( static fn ( $seen ) => $seen['parts']['classes'], $this->runs ) );
		foreach ( $this->runs as $run => $seen ) {
			foreach ( array_keys( $seen['parts']['onlyAlone'] ) as $key ) {
				$this->faults[] = "$run: $key comes with a prop value alone and not with all of them";
			}
		}
		$ran = self::merged( array_map(
			static fn ( $seen ) => [ 'statements' => $seen['statements'], 'outcomes' => $seen['outcomes'] ], $this->runs ) );
		[ $coverage, $faults ] = self::coverage( $points, $ran, $unreachable );
		array_push( $this->faults, ...$faults );
		$paths = array_filter( array_map( 'strval', array_keys( $tally['states'] ) ), 'strlen' );
		sort( $paths );
		$keys = $onlyImpossible = [];
		foreach ( $paths as $path ) {
			if ( isset( $tally['states'][$path]['possible'] ) ) {
				$keys[] = $this->key( $path, $tally, $classes, $origins, $schema );
			} else {
				$onlyImpossible[] = $path;
			}
		}
		$readers = array_unique( array_map( static fn ( $run ) => explode( ' ', $run )[1], array_keys( $this->runs ) ) );
		return [
			'path' => "query+$name",
			'rows' => "query.{$name}[]",
			'mediawiki' => array_values( $this->runs )[0]['version'],
			'counts' => $tally['rows'],
			'coverage' => array_replace( $coverage, [ 'unreachable' => (object)$unreachable ] ),
			'readers' => array_values( $readers ),
			'onlyImpossible' => $onlyImpossible,
			'keys' => $keys,
		];
	}

	/** The parameters of the request, beside the prop values, without which no row had the path. */
	private function with( string $path ): array {
		$sets = [];
		foreach ( $this->runs as $run => $seen ) {
			if ( isset( $seen['with'] ) ) {
				$sets += $seen['with'][$path] ?? [];
			} elseif ( isset( $seen['tally']['states'][$path]['possible'] ) ) {
				return []; // rows given to the method
			}
		}
		$sets = array_map( static fn ( $set ) => json_decode( $set, true ), array_keys( $sets ) );
		$with = array_values( array_intersect( ...$sets ) );
		if ( $with === [] && !in_array( [], $sets, true ) ) {
			$this->faults[] = "$path comes with one parameter or with another, which the facts can't say";
		}
		return $with;
	}

	private function key( string $path, array $tally, array $classes, array $origins, Schema $schema ): array {
		$key = Answer::keyOf( $path );
		$parts = Parts::of( $classes[$key] ?? [] );
		if ( $parts === null || $parts === [] ) {
			$this->faults[] = "$path: no set of prop values that was asked for brings it in every row";
			$parts = [];
		}
		// A reader who may ask for none of the values that bring a key says nothing of its absence.
		$values = array_merge( ...$parts );
		$asked = array_filter( $this->runs, static fn ( $seen ) =>
			$values === [ 'always' ] || array_intersect( $values, $seen['props'] ) !== [] );
		$types = array_map( 'strval', array_keys( $tally['types'][$path] ?? [] ) );
		sort( $types );
		$states = [];
		foreach ( [ 'possible', 'impossible' ] as $side ) {
			$found = array_map( 'strval', array_keys( $tally['states'][$path][$side] ?? [] ) );
			$missing = array_sum( array_map( static fn ( $seen ) => Tally::missing( $seen['tally'], $path, $side ), $asked ) );
			$states[$side] = [ 'missing' => $missing > 0 ]
				+ array_combine( self::STATES, array_map( static fn ( $s ) => in_array( $s, $found, true ), self::STATES ) );
		}
		$possible = $states['possible'];
		[ $columns, $kinds ] = Origins::of( $origins, $path, $types, $schema );
		$byRun = array_map( static fn ( $seen ) => $seen['parts']['classes'][$key] ?? [], $this->runs );
		return [
			'path' => $path,
			'types' => $types,
			'missing' => $possible['missing'],
			'zero' => $possible['zero'],
			'empty' => $possible['empty'],
			'null' => $possible['null'],
			'falseSeen' => $possible['false'],
			'onlyImpossible' => array_keys( array_filter( $states['impossible'],
				static fn ( $there, $state ) => $there && !$possible[$state], ARRAY_FILTER_USE_BOTH ) ),
			'parts' => $parts,
			'partly' => (object)Parts::partly( $byRun, array_map( static fn ( $seen ) => $seen['props'], $this->runs ) ),
			'with' => $this->with( $path ),
			'kinds' => $kinds,
			'columns' => $columns,
		];
	}

	/** What is in the facts and should not be: every text has to be one of the names that they are made
	 * of. A value of an answer that got into them is found here, whatever member it is in.
	 * @param array $facts read back from their JSON
	 * @param string[] $reasons of the impossible rows
	 * @param string[] $unreachable the reasons of the lines that no row can reach
	 * @param string[] $props
	 * @param string[] $with the parameters that the scenarios name
	 * @return string[] */
	public static function strange( array $facts, array $reasons, array $unreachable, array $props, array $with,
		Schema $schema ): array {
		$strange = [];
		$expect = static function ( bool $right, string $where, mixed $value ) use ( &$strange ) {
			if ( !$right ) {
				$strange[] = "$where: " . gettype( $value );
			}
		};
		$names = static function ( mixed $list, callable $known, string $where ) use ( $expect ) {
			$expect( is_array( $list ) && array_is_list( $list ), $where, $list );
			foreach ( (array)$list as $value ) {
				$expect( is_string( $value ) && $known( $value ), $where, $value );
			}
		};
		$oneOf = static fn ( array $known ) => static fn ( $value ) => in_array( $value, $known, true );
		$members = static function ( array $of, array $known, string $where ) use ( $expect ) {
			foreach ( array_keys( $of ) as $name ) {
				$expect( in_array( $name, $known, true ), "$where: a member that is not of the format", $name );
			}
		};
		$pair = static function ( mixed $pair, string $where ) use ( $expect ) {
			$expect( is_array( $pair ) && count( $pair ) === 2 && array_filter( $pair, 'is_int' ) === $pair, $where, $pair );
		};
		$members( $facts, [ 'path', 'rows', 'mediawiki', 'counts', 'coverage', 'readers', 'onlyImpossible', 'keys' ], 'facts' );
		$expect( preg_match( '/^query\+[a-z]+$/D', $facts['path'] ) === 1, 'path', $facts['path'] );
		$expect( preg_match( '/^query\.[a-z]+(\.[a-z]+)*\[\]$/D', $facts['rows'] ) === 1, 'rows', $facts['rows'] );
		$expect( preg_match( '/^1\.\d+\.\d+\S*$/D', $facts['mediawiki'] ) === 1, 'mediawiki', $facts['mediawiki'] );
		$members( $facts['counts'], [ 'possible', 'impossible' ], 'counts' );
		$expect( is_int( $facts['counts']['possible'] ), 'counts.possible', $facts['counts']['possible'] );
		foreach ( $facts['counts']['impossible'] as $reason => $times ) {
			$expect( in_array( $reason, $reasons, true ) && is_int( $times ), 'counts.impossible', $reason );
		}
		$members( $facts['coverage'], [ 'statements', 'outcomes', 'never', 'unreachable' ], 'coverage' );
		$pair( $facts['coverage']['statements'], 'coverage.statements' );
		$pair( $facts['coverage']['outcomes'], 'coverage.outcomes' );
		$isPoint = static fn ( $at ) => preg_match( '/^\w+\.php:\d+( true| false)?$/D', $at ) === 1;
		$names( $facts['coverage']['never'], $isPoint, 'coverage.never' );
		$names( array_keys( $facts['coverage']['unreachable'] ), $isPoint, 'coverage.unreachable' );
		$names( array_values( $facts['coverage']['unreachable'] ), $oneOf( $unreachable ), 'coverage.unreachable' );
		$names( $facts['readers'], $oneOf( [ 'anonymous', 'sysop', 'suppressor' ] ), 'readers' );
		$isPath = static fn ( $path ) => preg_match( '/^[a-z_][\w-]*(\[\]|\.[a-z_][\w-]*)*$/Di', $path ) === 1;
		$names( $facts['onlyImpossible'], $isPath, 'onlyImpossible' );
		$flags = [ 'missing', 'zero', 'empty', 'null', 'falseSeen' ];
		foreach ( $facts['keys'] as $i => $key ) {
			$where = "keys[$i]";
			$members( $key, [ 'path', 'types', ...$flags, 'onlyImpossible', 'parts', 'partly', 'with', 'kinds', 'columns' ], $where );
			$expect( $isPath( $key['path'] ), "$where.path", $key['path'] );
			foreach ( $flags as $flag ) {
				$expect( is_bool( $key[$flag] ), "$where.$flag", $key[$flag] );
			}
			$names( $key['types'], $oneOf( self::TYPES ), "$where.types" );
			$names( $key['onlyImpossible'], $oneOf( [ 'missing', ...self::STATES ] ), "$where.onlyImpossible" );
			foreach ( $key['parts'] as $part ) {
				$names( $part, $oneOf( [ 'always', ...$props ] ), "$where.parts" );
			}
			foreach ( $key['partly'] as $prop => $counts ) {
				$expect( in_array( $prop, $props, true ), "$where.partly", $prop );
				$pair( $counts, "$where.partly" );
			}
			$names( $key['with'], $oneOf( $with ), "$where.with" );
			$names( $key['kinds'], static fn ( $kind ) => in_array( $kind, $schema->kinds(), true ), "$where.kinds" );
			$names( $key['columns'], $schema->has( ... ), "$where.columns" );
		}
		return $strange;
	}
}
