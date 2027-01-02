<?php
/** One row of an answer, taken apart: what is at each path. */
class Answer {
	/** @var array<string,list<mixed>> by path, `[]` for the elements of an array; the row itself at `` */
	public array $at = [];

	/** @param string[] $opaque paths that are not opened: their keys are data */
	public function __construct( object $row, private readonly array $opaque ) {
		$this->open( $row, '' );
	}

	private function open( mixed $value, string $path ): void {
		$this->at[$path][] = $value;
		if ( in_array( $path, $this->opaque, true ) ) {
			return;
		}
		if ( is_object( $value ) ) {
			foreach ( get_object_vars( $value ) as $key => $inner ) {
				$this->open( $inner, $path === '' ? (string)$key : "$path.$key" );
			}
		} elseif ( is_array( $value ) ) {
			foreach ( $value as $inner ) {
				$this->open( $inner, $path . '[]' );
			}
		}
	}

	/** What is at a path as text, null where nothing is: two rows compare by it. */
	public function text( string $path ): ?string {
		return isset( $this->at[$path] ) ? json_encode( $this->at[$path] ) : null;
	}

	/** @return string[] */
	public function paths(): array {
		return array_values( array_filter( array_map( 'strval', array_keys( $this->at ) ), 'strlen' ) );
	}

	/** @return string[] the keys of the row itself */
	public function keys(): array {
		return array_map( 'strval', array_keys( get_object_vars( $this->at[''][0] ) ) );
	}

	/** The state of a key of the row itself, as the check prints it. */
	public function state( string $key ): string {
		return isset( $this->at[$key] ) ? self::stateOf( $this->at[$key][0] ) : 'absent';
	}

	/** The key that a path is under. */
	public static function keyOf( string $path ): string {
		return preg_replace( '/(\.|\[\]|\{\}).*$/s', '', $path );
	}

	/** The path that holds this one: '' for a key of the row. */
	public static function parentOf( string $path ): string {
		if ( str_ends_with( $path, '[]' ) ) {
			return substr( $path, 0, -2 );
		}
		$dot = strrpos( $path, '.' );
		return $dot === false ? '' : substr( $path, 0, $dot );
	}

	public static function stateOf( mixed $value ): string {
		return match ( true ) {
			$value === null => 'null',
			is_bool( $value ) => $value ? 'true' : 'false',
			$value === 0 => 'zero',
			$value === '' => 'empty',
			$value === [] => 'no elements',
			default => 'a value'
		};
	}

	/** The JSON type, `time` for a text that is one; null for null and for an empty text. */
	public static function typeOf( mixed $value ): ?string {
		return match ( true ) {
			$value === null, $value === '' => null,
			is_bool( $value ) => 'boolean',
			is_int( $value ) => 'integer',
			is_float( $value ) => 'float',
			is_object( $value ) => 'object',
			is_array( $value ) => 'array',
			preg_match( '/^-?\d{4,}-\d\d-\d\dT\d\d:\d\d:\d\dZ$/D', $value ) === 1 => 'time',
			default => 'string'
		};
	}
}
