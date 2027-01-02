<?php
/** Which prop values bring a key: its parts, each with its alternatives.
 *
 * For each row that has the key, the smallest sets of prop values that alone bring it with the same
 * value are found by asking for them. Rows with the same sets are one class. */
class Parts {
	/** No row is asked for a larger set: none of MediaWiki's keys needs three values at once. */
	private const LARGEST = 3;

	/** @var array<string,array<string,int>> key => the class as JSON => its rows */
	public array $classes = [];
	/** @var array<string,true> keys that came with some values and not with all */
	public array $onlyAlone = [];

	/**
	 * @param string[] $props
	 * @param callable(?array):?Answer $ask the same row, asked with these prop values (null: all)
	 */
	public function add( array $props, callable $ask ): void {
		$whole = $ask( null );
		if ( $whole === null ) {
			return;
		}
		$open = array_fill_keys( $whole->keys(), [] );
		foreach ( self::sets( $props ) as $sets ) {
			foreach ( $sets as $set ) {
				$answer = $ask( $set );
				foreach ( $answer?->keys() ?? [] as $key ) {
					if ( !isset( $open[$key] ) && $whole->text( $key ) === null ) {
						$this->onlyAlone[$key] = true;
					} elseif ( isset( $open[$key] ) && $answer->text( $key ) === $whole->text( $key ) ) {
						$open[$key][] = $set;
					}
				}
			}
			foreach ( array_keys( array_filter( $open ) ) as $key ) {
				$this->classes[$key] ??= [];
				Tally::count( $this->classes[$key], json_encode( $open[$key] ) );
				unset( $open[$key] );
			}
			if ( $open === [] ) {
				return;
			}
		}
		foreach ( array_keys( $open ) as $key ) {
			$this->classes[$key] ??= [];
			Tally::count( $this->classes[$key], '[]' );
		}
	}

	/** No prop value, then each one, then the pairs, then the sets of three.
	 * @return iterable<list<string[]>> */
	private static function sets( array $props ): iterable {
		yield [ [] ];
		for ( $size = 1; $size <= min( self::LARGEST, count( $props ) ); $size++ ) {
			yield self::ofSize( $props, $size );
		}
	}

	/** @return list<string[]> the subsets of this size, in the order of the values */
	public static function ofSize( array $values, int $size ): array {
		if ( $size === 0 ) {
			return [ [] ];
		}
		$out = [];
		foreach ( array_values( $values ) as $i => $first ) {
			foreach ( self::ofSize( array_slice( $values, $i + 1 ), $size - 1 ) as $rest ) {
				$out[] = [ $first, ...$rest ];
			}
		}
		return $out;
	}

	/**
	 * The parts of a key over all its classes, null where no set of values that was asked for does.
	 *
	 * @param array<string,int> $classes
	 * @return ?list<string[]>
	 */
	public static function of( array $classes ): ?array {
		$classes = array_map( static fn ( $c ) => json_decode( $c, true ), array_keys( $classes ) );
		if ( in_array( [], $classes, true ) ) {
			return null;
		}
		$asked = array_values( array_filter( $classes, static fn ( $sets ) => $sets !== [ [] ] ) );
		$unasked = count( $asked ) < count( $classes ) ? [ [ 'always' ] ] : [];
		if ( $asked === [] ) {
			return $unasked;
		}
		$values = array_values( array_unique( array_merge( ...array_merge( ...$asked ) ) ) );
		sort( $values );
		$enough = static function ( array $chosen ) use ( $asked ): bool {
			foreach ( $asked as $sets ) {
				if ( !array_filter( $sets, static fn ( $set ) => array_diff( $set, $chosen ) === [] ) ) {
					return false;
				}
			}
			return true;
		};
		$smallest = null;
		for ( $size = 1; $smallest === null; $size++ ) {
			foreach ( self::ofSize( $values, $size ) as $chosen ) {
				if ( $enough( $chosen ) ) {
					$smallest = $chosen;
					break;
				}
			}
		}
		// The alternatives of a value do in its place, whatever stands for the other parts.
		$parts = [];
		foreach ( $smallest as $i => $value ) {
			$parts[$i] = [ $value ];
			foreach ( array_diff( $values, $smallest ) as $other ) {
				if ( $enough( array_replace( $smallest, [ $i => $other ] ) ) ) {
					$parts[$i][] = $other;
				}
			}
			sort( $parts[$i] );
		}
		foreach ( self::choices( $parts ) as $chosen ) {
			if ( !$enough( $chosen ) ) {
				$parts = array_map( static fn ( $value ) => [ $value ], $smallest );
				break;
			}
		}
		return array_merge( $unasked, $parts );
	}

	/** One alternative of each part, in every way. */
	public static function choices( array $parts ): array {
		$out = [ [] ];
		foreach ( $parts as $part ) {
			$next = [];
			foreach ( $out as $chosen ) {
				foreach ( $part as $value ) {
					$next[] = [ ...$chosen, $value ];
				}
			}
			$out = $next;
		}
		return $out;
	}

	/** The values that alone bring the key in some of its rows and not in all, with both counts.
	 * @param array<string,array<string,int>> $byRun the classes by run
	 * @param array<string,string[]> $propsOf the prop values of each run
	 * @return array<string,array{int,int}> */
	public static function partly( array $byRun, array $propsOf ): array {
		$counts = [];
		foreach ( $byRun as $run => $classes ) {
			foreach ( $classes as $class => $rows ) {
				$sets = json_decode( $class, true );
				foreach ( $propsOf[$run] as $prop ) {
					$counts[$prop][1] = ( $counts[$prop][1] ?? 0 ) + $rows;
					$alone = $sets === [ [] ] || in_array( [ $prop ], $sets, true );
					$counts[$prop][0] = ( $counts[$prop][0] ?? 0 ) + ( $alone ? $rows : 0 );
				}
			}
		}
		ksort( $counts );
		return array_map( static fn ( $c ) => [ $c[0], $c[1] ],
			array_filter( $counts, static fn ( $c ) => $c[0] > 0 && $c[0] < $c[1] ) );
	}
}
