<?php
/** What a binding made from a metadata file asks for, and what it reads from the answer. */
class Selections {
	/** The user of an answer is read with its flags, which have no lines. */
	private const FLAGS = [ 'anon', 'temp', 'userhidden' ];

	/** @var array<string,array{group:string,parts:list<string[]>,reads:string[]}> by key */
	private array $lines = [];
	/** @var string[] the groups of the head `default`, or the prop parameter's own */
	private array $default;
	/** @var string[] the paths of the keys inside others */
	private array $nested = [];
	/** @var array<string,int> how many lines each key has */
	private array $times = [];
	/** @var string[] what is wrong with the file: it would be checked only in part */
	public readonly array $faults;

	/** @param string[] $defaults the prop values that the module sends when it is asked for none */
	public function __construct( string $text, array $defaults ) {
		$this->default = $defaults;
		$columns = null;
		$named = [];
		// As codegen's `BindingFile` reads it: a mark of the byte order and CRLF are no fault.
		$text = str_replace( "\r\n", "\n", preg_replace( '/^\xEF\xBB\xBF/', '', $text ) );
		foreach ( explode( "\n", rtrim( $text ) ) as $number => $line ) {
			if ( str_starts_with( $line, '# default: ' ) ) {
				$this->default = $named = explode( '|', substr( $line, strlen( '# default: ' ) ) );
			} elseif ( $line !== '' && $line[0] !== '#' ) {
				$cells = explode( "\t", $line );
				if ( $columns === null ) {
					$columns = $cells;
				} elseif ( count( $cells ) !== count( $columns ) ) {
					throw new RuntimeException( 'line ' . ( $number + 1 ) . ': not a cell for each column' );
				} else {
					$this->add( array_combine( $columns, $cells ) );
				}
			}
		}
		if ( $this->lines === [] ) {
			throw new RuntimeException( 'there is no line of a key' );
		}
		$faults = array_map( static fn ( $key ) => "the key $key twice",
			array_keys( array_filter( $this->times, static fn ( $times ) => $times > 1 ) ) );
		foreach ( array_diff( $named, array_column( $this->lines, 'group' ) ) as $name ) {
			$faults[] = "the head `default` names `$name`, which is no group";
		}
		foreach ( $this->nested as $path ) {
			if ( !isset( $this->lines[Answer::keyOf( $path )] ) ) {
				$faults[] = "$path: there is no line of " . Answer::keyOf( $path );
			}
		}
		$this->faults = $faults;
	}

	private function add( array $line ): void {
		$key = $line['key'];
		$this->times[$key] = ( $this->times[$key] ?? 0 ) + 1;
		if ( Answer::keyOf( $key ) !== $key ) {
			$this->nested[] = $key;
			return; // it comes with the key that it is under, whose whole value is compared
		}
		if ( $line['group'][0] === '?' || $line['prop'][0] === '?' ) {
			throw new RuntimeException( "$key: its group or its prop is open" );
		}
		$parts = array_map( static fn ( $part ) => explode( '|', $part ), explode( '&', $line['prop'] ) );
		$this->lines[$key] = [
			'group' => $line['group'] !== '-' ? $line['group'] : ( $parts === [ [ 'always' ] ] ? $key : $line['prop'] ),
			'parts' => array_values( array_filter( $parts, static fn ( $part ) => $part !== [ 'always' ] ) ),
			'reads' => $line['type'] === 'actor' ? [ $key, ...self::FLAGS ] : [ $key ],
		];
	}

	/** The keys, nested ones too, that are in none of these paths.
	 * @param string[] $paths of all the answers that were compared
	 * @param string[] $opaque keys that are not opened, so nothing is known of what is inside
	 * @return string[] */
	public function notIn( array $paths, array $opaque ): array {
		$in = static function ( string $key ) use ( $paths ): bool {
			$pattern = str_replace( '\{\}', '\.[^.\[]+', preg_quote( $key, '/' ) ); // `{}` is a key that is data
			return preg_grep( "/^$pattern$/D", $paths ) !== [];
		};
		$keys = [ ...array_map( 'strval', array_keys( $this->lines ) ),
			...array_filter( $this->nested, static fn ( $path ) => !in_array( Answer::keyOf( $path ), $opaque, true ) ) ];
		$out = array_values( array_filter( $keys, static fn ( $key ) => !$in( $key ) ) );
		sort( $out );
		return $out;
	}

	/** @return string[] every prop value of the file */
	public function props(): array {
		return array_values( array_unique( array_merge( ...array_merge( ...array_column( $this->lines, 'parts' ) ) ) ) );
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
	 * @param string[] $refused the prop values that this reader may not ask for. MediaWiki answers a
	 *  selection with one of them with an error, which misleads nobody, so it is left out.
	 * @return array{differences:array<string,int>,seen:array<string,true>,rows:int,skipped:int} */
	public function check( iterable $sample, array $refused ): array {
		$selections = [];
		$skipped = 0;
		foreach ( $this->all() as $selection ) {
			if ( array_intersect( $selection['props'], $refused ) !== [] ) {
				$skipped++;
			} else {
				$selections[json_encode( $selection['props'] )][] = $selection;
			}
		}
		$differences = $seen = [];
		$rows = 0;
		foreach ( $sample as $ask ) {
			$whole = $ask( null );
			if ( $whole === null ) {
				continue;
			}
			$rows++;
			$seen += array_fill_keys( $whole->paths(), true );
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
		return [ 'differences' => $differences, 'seen' => $seen, 'rows' => $rows, 'skipped' => $skipped ];
	}
}
