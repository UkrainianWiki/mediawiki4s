<?php
/** One run of a module for one reader: {facts|check} {method|requests} {module} {reader}. */
require_once '/var/www/html/maintenance/Maintenance.php';
require_once __DIR__ . '/load.php';

class RunRows extends Maintenance {
	public function __construct() {
		parent::__construct();
		foreach ( [ 'what', 'way', 'module', 'reader' ] as $name ) {
			$this->addArg( $name, '' );
		}
	}

	public function execute() {
		foreach ( [ 'Api', 'MadeUp', 'Rows', 'Requests' ] as $class ) {
			require_once __DIR__ . "/$class.php";
		}
		[ $what, $way, $name, $reader ] = array_map( $this->getArg( ... ), [ 0, 1, 2, 3 ] );
		$start = microtime( true );
		$given = givenFor( $name );
		$schema = new Schema( MadeUp::values() );
		$module = new ListModule( new Api( $reader ), $name, $reader, $given['refused'] ?? [] );
		$rows = $way === 'method'
			? new GivenRows( $module, $given, $schema, $reader ) : new Requests( $module, $given, $schema, $reader );
		// A column that the module reads and the rows lack is a fault of the rows; else PHP's warnings
		// about made-up values are MediaWiki's own.
		set_error_handler( static function ( int $level, string $text, string $file, int $line ) use ( $rows ) {
			if ( str_starts_with( $text, 'Undefined property' ) ) {
				$rows->faults["$text at " . basename( $file ) . ":$line"] = true;
			}
			return true;
		} );
		Counters::reset();
		if ( $what === 'facts' ) {
			$rows->explore();
			$parts = new Parts;
			foreach ( $rows->sample( Rows::FACTS ) as $ask ) {
				$parts->add( $module->props, $ask );
			}
			$seen = [
				'props' => $module->props, 'tally' => $rows->tally, 'origins' => $rows->origins, 'parts' => $parts,
				'statements' => Counters::$statements, 'outcomes' => Counters::$outcomes, 'version' => MW_VERSION,
			] + ( $rows instanceof Requests ? [ 'with' => $rows->with ] : [] );
		} else {
			$selections = new Selections( file_get_contents( "/tmp/files/query+$name.tsv" ), $module->defaults );
			foreach ( array_diff( $selections->props(), $module->props, $module->refused ) as $prop ) {
				$rows->faults["the module has no prop value $prop"] = true;
			}
			$seen = $selections->check( $rows->sample( Rows::CHECK ), $module->refused );
		}
		writeJson( SEEN . "/$name/$what-$way-$reader.json",
			$seen + [ 'errors' => $rows->errors, 'faults' => array_keys( $rows->faults ) ] );
		printf( "  %s, %s: %s, %.0f s\n", $way === 'method' ? 'rows given to the method' : 'requests', $reader,
			$rows->done(), microtime( true ) - $start );
	}
}
$maintClass = RunRows::class;
require_once RUN_MAINTENANCE_IF_MAIN;
