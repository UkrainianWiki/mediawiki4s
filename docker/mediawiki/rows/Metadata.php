<?php
/** The metadata file of a module's binding, as codegen's `BindingFile` reads it. */
class Metadata {
	private const DEFAULT = '# default: ';
	private const CHECKED = '# checked: ';
	private const FINGERPRINT_LENGTH = 16;

	/** @var ?string[] the groups of the head `default` */
	public readonly ?array $default;
	/** @var list<array<string,string>> the cells of each key, by column */
	public readonly array $lines;
	private readonly string $text;

	public function __construct( string $text ) {
		// A mark of the byte order and CRLF are no fault.
		$this->text = str_replace( "\r\n", "\n", preg_replace( '/^\xEF\xBB\xBF/', '', $text ) );
		$default = $columns = null;
		$lines = [];
		foreach ( explode( "\n", rtrim( $this->text, "\n" ) ) as $number => $line ) {
			if ( str_starts_with( $line, self::DEFAULT ) ) {
				$default = explode( '|', substr( $line, strlen( self::DEFAULT ) ) );
			} elseif ( $line !== '' && $line[0] !== '#' ) {
				$cells = explode( "\t", $line );
				if ( $columns === null ) {
					$columns = $cells;
				} elseif ( count( $cells ) !== count( $columns ) ) {
					throw new RuntimeException( 'line ' . ( $number + 1 ) . ': not a cell for each column' );
				} else {
					$lines[] = array_combine( $columns, $cells );
				}
			}
		}
		if ( $lines === [] ) {
			throw new RuntimeException( 'there is no line of a key' );
		}
		$this->default = $default;
		$this->lines = $lines;
	}

	/** Of what a check depends on: `default`, and the key, group, prop and type of each line. codegen's
	 * `BindingFile.fingerprint` makes the same of the same file. */
	public function fingerprint(): string {
		$lines = $this->lines;
		usort( $lines, static fn ( $a, $b ) => strcmp( $a['key'], $b['key'] ) );
		$text = "default\t" . ( $this->default === null ? '-' : implode( '|', $this->default ) ) . "\n";
		foreach ( $lines as $line ) {
			$text .= "$line[key]\t$line[group]\t$line[prop]\t$line[type]\n";
		}
		return substr( hash( 'sha256', $text ), 0, self::FINGERPRINT_LENGTH );
	}

	/** The file's text with what a check found. One without a fault puts the fingerprint in the head. One
	 * with a difference takes the head out, whatever it said: the file is known to be wrong. One that only
	 * left something unchecked takes an earlier fingerprint out, and keeps the reason of a file that can't
	 * be checked. */
	public function after( bool $right, bool $differs = false ): string {
		$drop = $right || $differs ? '' : '(?!no, )';
		$text = preg_replace( '/^' . self::CHECKED . "$drop.*\n/m", '', $this->text );
		// It is the last head, before the line of the columns.
		return $right ? preg_replace( '/^(?!#)/m', self::CHECKED . $this->fingerprint() . "\n", $text, 1 ) : $text;
	}
}
