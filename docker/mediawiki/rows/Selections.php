<?php
/** What a binding made from a metadata file asks for, and what it reads from the answer. */
class Selections {
	/** The user of an answer is read with its flags, which have no lines. */
	private const FLAGS = [ 'anon', 'temp', 'userhidden' ];

	/** @var array<string,array{group:string,parts:list<string[]>,reads:string[]}> by key */
	private array $lines = [];
	/** @var string[] the groups of the head `default`, or the prop parameter's own */
	private array $default;

	/** @param string[] $defaults the prop values that the module sends when it is asked for none */
	public function __construct( string $file, string $text, array $defaults ) {
		$this->default = $defaults;
		$columns = null;
		foreach ( explode( "\n", rtrim( $text ) ) as $number => $line ) {
			if ( str_starts_with( $line, '# default: ' ) ) {
				$this->default = explode( '|', substr( $line, strlen( '# default: ' ) ) );
			} elseif ( $line !== '' && $line[0] !== '#' ) {
				$cells = explode( "\t", $line );
				if ( $columns === null ) {
					$columns = $cells;
				} elseif ( count( $cells ) !== count( $columns ) ) {
					throw new RuntimeException( "$file: line " . ( $number + 1 ) . ': not a cell for each column' );
				} else {
					$this->add( $file, array_combine( $columns, $cells ) );
				}
			}
		}
		if ( $this->lines === [] ) {
			throw new RuntimeException( "$file has no line of a key" );
		}
	}

	private function add( string $file, array $line ): void {
		$key = $line['key'];
		if ( Answer::keyOf( $key ) !== $key ) {
			return; // it comes with the key that it is under, whose whole value is compared
		}
		if ( $line['group'][0] === '?' || $line['prop'][0] === '?' ) {
			throw new RuntimeException( "$file: $key: its group or its prop is open" );
		}
		$parts = array_map( static fn ( $part ) => explode( '|', $part ), explode( '&', $line['prop'] ) );
		$this->lines[$key] = [
			'group' => $line['group'] !== '-' ? $line['group'] : ( $parts === [ [ 'always' ] ] ? $key : $line['prop'] ),
			'parts' => array_values( array_filter( $parts, static fn ( $part ) => $part !== [ 'always' ] ) ),
			'reads' => $line['type'] === 'actor' ? [ $key, ...self::FLAGS ] : [ $key ],
		];
	}

	/** @return string[] */
	public function keys(): array {
		return array_map( 'strval', array_keys( $this->lines ) );
	}

	/** What the generated code asks for: one value of each part, and of a part with alternatives one that
	 * is asked for anyway, else the first.
	 * @param list<string[]> $parts
	 * @return string[] */
	public static function asked( array $parts ): array {
		$asked = [];
		foreach ( $parts as $part ) {
			if ( count( $part ) === 1 ) {
				$asked[$part[0]] = true;
			}
		}
		foreach ( $parts as $part ) {
			if ( array_intersect_key( $asked, array_flip( $part ) ) === [] ) {
				$asked[$part[0]] = true;
			}
		}
		$asked = array_map( 'strval', array_keys( $asked ) );
		sort( $asked );
		return $asked;
	}

	/** Every selection: each field alone, with each of its alternatives; each group; the default.
	 * @return list<array{name:string,props:string[],reads:string[]}> a field alone has no name */
	public function all(): array {
		$out = $groups = [];
		foreach ( $this->lines as $line ) {
			foreach ( Parts::choices( $line['parts'] ) as $props ) {
				$out[] = [ 'name' => '', 'props' => $props, 'reads' => $line['reads'] ];
			}
			$groups[$line['group']][] = $line;
		}
		$named = array_map( null, array_map( 'strval', array_keys( $groups ) ), array_values( $groups ) );
		$default = array_merge( ...array_values( array_intersect_key( $groups, array_flip( $this->default ) ) ) );
		if ( $default !== [] ) {
			$named[] = [ 'default', $default ];
		}
		foreach ( $named as [ $name, $lines ] ) {
			$out[] = [
				'name' => $name,
				'props' => self::asked( array_merge( ...array_column( $lines, 'parts' ) ) ),
				'reads' => array_merge( ...array_column( $lines, 'reads' ) ),
			];
		}
		return $out;
	}

	/** What each selection reads otherwise than the request for everything, in all these rows.
	 * @param iterable<callable(?array):?Answer> $sample
	 * @return array{differences:array<string,int>,seen:array<string,true>,rows:int} */
	public function check( iterable $sample ): array {
		$selections = [];
		foreach ( $this->all() as $selection ) {
			$selections[json_encode( $selection['props'] )][] = $selection;
		}
		$differences = $seen = [];
		$rows = 0;
		foreach ( $sample as $ask ) {
			$whole = $ask( null );
			if ( $whole === null ) {
				continue;
			}
			$rows++;
			$seen += array_fill_keys( $whole->keys(), true );
			foreach ( $selections as $props => $same ) {
				$answer = $ask( json_decode( $props, true ) );
				foreach ( $same as [ 'name' => $name, 'reads' => $reads ] ) {
					foreach ( $reads as $key ) {
						if ( $answer?->text( $key ) !== $whole->text( $key ) ) {
							[ $was, $is ] = [ $whole->state( $key ), $answer?->state( $key ) ?? 'no row' ];
							Tally::count( $differences, ( $name === '' ? '' : "$name." )
								. "$key: $was as " . ( $was === $is ? "another $is" : $is ) );
						}
					}
				}
			}
		}
		return [ 'differences' => $differences, 'seen' => $seen, 'rows' => $rows ];
	}
}
