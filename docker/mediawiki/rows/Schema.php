<?php
/** MediaWiki's tables, and the values that a made-up row may have in each column. */
class Schema {
	/** An old time, in the form of the database: the year of the first wiki. */
	private const OLD = '20010115192713';
	private const OTHER_TIME = '20250607080910';

	/** @var array<string,array> `{table}.{column}` => its type, as sql/tables.json has it */
	private array $columns = [];
	/** @var array<string,string> `{table}.{column}` => kind */
	private array $kinds = [];

	/** @param array<string,list<mixed>> $values the values by hand, where they are not those of the type */
	public function __construct( private readonly array $values ) {
		foreach ( json_decode( file_get_contents( '/var/www/html/sql/tables.json' ), true ) as $table ) {
			foreach ( $table['columns'] as $column ) {
				$options = $column['options'];
				$this->columns["{$table['name']}.{$column['name']}"] = [
					'type' => $column['type'],
					'null' => !( $options['notnull'] ?? false ),
					'auto' => $options['autoincrement'] ?? false,
				];
			}
		}
		foreach ( file( __DIR__ . '/columns.tsv', FILE_IGNORE_NEW_LINES ) as $line ) {
			if ( $line !== '' && $line[0] !== '#' && $line !== "column\tkind" ) {
				[ $column, $kind ] = explode( "\t", $line );
				$this->kinds[$this->known( $column )] = $kind;
			}
		}
		array_map( $this->known( ... ), array_keys( $values ) );
	}

	private function known( string $column ): string {
		if ( !$this->has( $column ) ) {
			throw new RuntimeException( "MediaWiki has no column $column" );
		}
		return $column;
	}

	public function kind( string $column ): ?string {
		return $this->kinds[$column] ?? null;
	}

	/** @return string[] */
	public function kinds(): array {
		return array_values( array_unique( $this->kinds ) );
	}

	public function has( string $column ): bool {
		return isset( $this->columns[$column] );
	}

	public function isKey( string $column ): bool {
		return $this->columns[$this->known( $column )]['auto'];
	}

	/** An ordinary value that is not the one given. */
	private function other( string $column, mixed $value ): mixed {
		$type = $this->columns[$column]['type'];
		return match ( true ) {
			$type === 'mwtimestamp' => self::OTHER_TIME,
			is_int( $value ) && $value !== 0 => $value + 500,
			is_float( $value ) => $value / 2,
			is_string( $value ) && $value !== '' => "{$value}_other",
			in_array( $type, [ 'binary', 'blob', 'string', 'text', 'mwenum' ] ) => 'Example_other',
			default => 777001
		};
	}

	/** The values that the type allows beside ordinary ones. */
	private function special( string $column ): array {
		$type = $this->columns[$column];
		if ( $type['auto'] ) {
			return [];
		}
		return array_merge( $type['null'] ? [ null ] : [], match ( $type['type'] ) {
			'mwtinyint' => [ 0, 1 ],
			'mwtimestamp' => [ self::OLD ],
			'binary', 'blob', 'string', 'text', 'mwenum' => [ '' ],
			default => [ 0 ]
		} );
	}

	/** Every value that a column with this one is changed to. */
	public function changes( string $column, mixed $value ): array {
		$all = $this->values[$this->known( $column )]
			?? array_merge( $this->special( $column ),
				$this->columns[$column]['type'] === 'mwtinyint' ? [] : [ $this->other( $column, $value ) ] );
		return array_values( array_filter( $all, static fn ( $v ) => $v !== $value ) );
	}

	/** Every value of a column in the rows that are given to a method; `$sample` is an ordinary one. */
	public function all( string $column, mixed $sample ): array {
		if ( isset( $this->values[$this->known( $column )] ) ) {
			return $this->values[$column];
		}
		$special = $this->special( $column );
		if ( $this->columns[$column]['type'] === 'mwtinyint' ) {
			return $special;
		}
		$ordinary = in_array( $sample, [ null, 0, '' ], true ) ? $this->other( $column, $sample ) : $sample;
		return array_merge( $special, [ $ordinary ] );
	}

	/** Whether an answer's value is the cell's: the same, or as MediaWiki writes a time, a hash or a title. */
	public static function shows( mixed $value, mixed $cell ): bool {
		if ( !is_scalar( $value ) || is_bool( $value ) || !is_scalar( $cell ) || strlen( (string)$cell ) < 2 ) {
			return false;
		}
		[ $value, $cell ] = [ (string)$value, (string)$cell ];
		$title = str_replace( '_', ' ', $cell );
		return $value === $cell || $value === $title || str_ends_with( $value, ":$title" )
			|| ( preg_match( '/^\d{14}$/', $cell ) && $value === wfTimestamp( TS_ISO_8601, $cell ) )
			|| ( preg_match( '/^[0-9a-z]{31}$/', $cell ) && $value === \Wikimedia\base_convert( $cell, 36, 16, 40 ) );
	}

	/** Whether the cell is a longer text with the value in it, as the parameters of a log entry. */
	public static function holds( mixed $cell, mixed $value ): bool {
		return is_string( $cell ) && is_scalar( $value ) && !is_bool( $value )
			&& strlen( (string)$value ) > 4 && str_contains( $cell, (string)$value );
	}
}
