<?php
/** Puts a counter before every statement and around the condition of every `if`, in the code that
 * builds a row. The image has neither xdebug nor pcov. Lines keep their numbers. */
class Instrument {
	/** @var array{statements: string[], outcomes: string[]} every counter that was put in */
	public array $points = [ 'statements' => [], 'outcomes' => [] ];

	/**
	 * @param string $file the name for the counters
	 * @param string $code
	 * @param string[] $where names of functions, or [ 'from' => text of the first line, 'to' => text of
	 *   the line after the last one ], each text found on one line only
	 */
	public function code( string $file, string $code, array $where ): string {
		$tokens = PhpToken::tokenize( $code );
		[ $first, $after ] = isset( $where['from'] )
			? [ self::lineOf( $file, $code, $where['from'] ), self::lineOf( $file, $code, $where['to'] ) ]
			: [ null, null ];
		$functions = $first === null ? $where : [];
		$found = [];
		$out = '';
		$inside = false; // within the code to count
		$awaitsBody = false; // after the name of a function, before its `{`
		$depth = 0; // of `{ }` blocks within that code
		$round = 0; // of `( )`, `[ ]` and the braces of a `match`: no statement begins in them
		$braces = []; // what each open `{` is: a block or a part of an expression
		$fresh = false; // a statement begins at the next token
		$match = false; // after `match`, before its `{`
		$case = false; // after `case` or `default`, before its `:`
		$if = false; // after `if`, before its `(`
		$conditions = []; // the depths of `(` at which a counted condition ends
		foreach ( $tokens as $i => $token ) {
			$text = $token->text;
			if ( $first !== null && !$inside && $found === [] && $token->line >= $first && !$token->isIgnorable() ) {
				$inside = $fresh = true;
				$depth = 1;
				$found[] = $where['from'];
			}
			if ( $inside && $first !== null && $token->line >= $after ) {
				$inside = false;
			}
			if ( !$inside && !$awaitsBody && $token->is( T_FUNCTION ) ) {
				$name = self::nextText( $tokens, $i );
				if ( in_array( $name, $functions, true ) ) {
					$awaitsBody = true;
					$found[] = $name;
				}
			}
			if ( $awaitsBody ) {
				$round += match ( $text ) { '(' => 1, ')' => -1, default => 0 };
				if ( $text === '{' && $round === 0 ) {
					$awaitsBody = false;
					$inside = $fresh = true;
					$depth = 1;
				} elseif ( $text === ';' && $round === 0 ) {
					throw new RuntimeException( "$file: the function $name has no body" );
				}
				$out .= $text;
				continue;
			}
			if ( !$inside ) {
				$out .= $text;
				continue;
			}
			if ( $fresh && !$token->isIgnorable() ) {
				$fresh = false;
				// The `;` after a closure's `}` belongs to the statement before it.
				if ( $text !== '}' && $text !== ';' && !$token->is( [ T_ELSE, T_ELSEIF, T_CASE, T_DEFAULT, T_CATCH, T_FINALLY ] ) ) {
					$at = "$file:{$token->line}";
					$this->points['statements'][] = $at;
					$out .= "\\Counters::statement('$at');";
				}
			}
			if ( $round === 0 && $token->is( [ T_IF, T_ELSEIF ] ) ) {
				$if = true;
			} elseif ( $token->is( T_MATCH ) ) {
				$match = true;
			} elseif ( $round === 0 && $token->is( [ T_CASE, T_DEFAULT ] ) ) {
				$case = true;
			} elseif ( $case && $round === 0 && $text === ':' ) {
				$case = false;
				$fresh = true;
			} elseif ( $text === '(' || $text === '[' || $text === '#[' ) {
				$round++;
				if ( $if && $text === '(' ) {
					$if = false;
					$at = "$file:{$token->line}";
					array_push( $this->points['outcomes'], "$at true", "$at false" );
					$conditions[] = $round;
					$out .= "(\\Counters::outcome('$at',";
					continue;
				}
			} elseif ( $text === ')' || $text === ']' ) {
				if ( $conditions !== [] && end( $conditions ) === $round ) {
					array_pop( $conditions );
					$out .= ')';
				}
				$round--;
			} elseif ( $text === '{' || $token->is( [ T_CURLY_OPEN, T_DOLLAR_OPEN_CURLY_BRACES ] ) ) {
				// `"{$x}"` and the body of a `match` hold no statements; nor is one counted in a closure
				// that is an argument.
				$block = $token->id === ord( '{' ) && !$match && $round === 0;
				if ( $token->id === ord( '{' ) ) {
					$match = false;
				}
				$braces[] = $block;
				if ( $block ) {
					$depth++;
					$fresh = true;
				} else {
					$round++;
				}
			} elseif ( $text === '}' ) {
				if ( $braces !== [] && !array_pop( $braces ) ) {
					$round--;
				} else {
					$depth--;
					$fresh = true;
					if ( $depth === 0 ) {
						$inside = $fresh = false;
					}
				}
			} elseif ( $text === ';' && $round === 0 ) {
				$fresh = true;
			}
			$out .= $text;
		}
		$missing = array_diff( $first === null ? $functions : [ $where['from'] ], $found );
		if ( $missing !== [] ) {
			throw new RuntimeException( "$file has no function " . implode( ', ', $missing ) );
		}
		return $out;
	}

	private static function nextText( array $tokens, int $i ): string {
		for ( $i++; $tokens[$i]->isIgnorable() || $tokens[$i]->text === '&'; $i++ );
		return $tokens[$i]->text;
	}

	private static function lineOf( string $file, string $code, string $text ): int {
		$lines = array_keys( array_filter( explode( "\n", $code ), static fn ( $l ) => str_contains( $l, $text ) ) );
		if ( count( $lines ) !== 1 ) {
			throw new RuntimeException( "$file: `$text` is on " . count( $lines ) . ' lines, not on one' );
		}
		return $lines[0] + 1;
	}
}
