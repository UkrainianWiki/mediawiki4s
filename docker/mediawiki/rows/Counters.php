<?php
/** Which statements and which outcomes of a condition ran. PHP loads this before every script, and the
 * code that `instrument.php` put counters into calls it. */
class Counters {
	/** @var array<string,int> by `{file}:{line}` */
	public static array $statements = [];
	/** @var array<string,int> by `{file}:{line} {true|false}` */
	public static array $outcomes = [];

	public static function statement( string $at ): void {
		self::$statements[$at] = ( self::$statements[$at] ?? 0 ) + 1;
	}

	/** Gives the condition's value back. */
	public static function outcome( string $at, mixed $value ): mixed {
		$key = $at . ( $value ? ' true' : ' false' );
		self::$outcomes[$key] = ( self::$outcomes[$key] ?? 0 ) + 1;
		return $value;
	}

	public static function reset(): void {
		self::$statements = self::$outcomes = [];
	}
}
