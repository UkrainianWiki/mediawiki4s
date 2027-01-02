<?php
/** A rule asked for a column that these rows do not have. */
class UnknownColumn extends RuntimeException {
}

/** The columns of the rows that an answer is made from, as the rules about impossible rows see them. */
class Cells {
	public function __construct( private readonly array $cells ) {
	}

	public function __get( string $column ): mixed {
		if ( !array_key_exists( $column, $this->cells ) ) {
			throw new UnknownColumn( $column );
		}
		return $this->cells[$column];
	}

	/** For `??`. */
	public function __isset( string $column ): bool {
		return $this->__get( $column ) !== null;
	}
}

/** The rows that no code of MediaWiki writes, or that the query leaves out for the reader. */
class Impossible {
	/** @param array<string,callable(Cells,string):bool> $rules by reason */
	public function __construct( private readonly array $rules, private readonly string $reader ) {
	}

	/** Why the row is impossible, or null. A rule about a column that the rows lack says nothing. */
	public function why( Cells $cells ): ?string {
		return $this->all( $cells )[0] ?? null;
	}

	/** @return string[] every reason */
	public function all( Cells $cells ): array {
		$reasons = [];
		foreach ( $this->rules as $reason => $rule ) {
			try {
				if ( $rule( $cells, $this->reader ) ) {
					$reasons[] = $reason;
				}
			} catch ( UnknownColumn ) {
				continue;
			}
		}
		return $reasons;
	}
}
