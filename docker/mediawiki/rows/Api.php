<?php
use MediaWiki\Api\ApiMain;
use MediaWiki\Api\ApiQueryBase;
use MediaWiki\Api\ApiResult;
use MediaWiki\Api\ApiUsageException;
use MediaWiki\Context\RequestContext;
use MediaWiki\MediaWikiServices;
use MediaWiki\Request\FauxRequest;
use MediaWiki\User\User;
use Wikimedia\ParamValidator\ParamValidator;

/** A request that MediaWiki answered with an error. */
class ApiError extends RuntimeException {
}

/** MediaWiki's API, asked within PHP: no server, no network. */
class Api {
	public const READERS = [ 'anonymous', 'sysop', 'suppressor' ];

	/** An answer as `formatversion=2` sends it. */
	private const TRANSFORM = [ 'Types' => [ 'AssocAsObject' => true ], 'Strip' => 'all' ];

	public function __construct( private readonly string $reader ) {
	}

	private function user(): User {
		$users = MediaWikiServices::getInstance()->getUserFactory();
		return match ( $this->reader ) {
			'anonymous' => $users->newAnonymous( '198.51.100.7' ),
			'sysop' => $users->newFromName( 'ExampleSysop' ),
			'suppressor' => $users->newFromName( 'ExampleSuppressor' ),
		};
	}

	/** Runs a request and gives the whole API back, or throws an ApiError. */
	public function run( array $params ): ApiMain {
		$context = new RequestContext;
		$context->setRequest( new FauxRequest( $params + [ 'format' => 'json', 'formatversion' => '2' ] ) );
		$context->setUser( $this->user() );
		$context->setLanguage( 'en' );
		$main = new ApiMain( $context );
		try {
			$main->execute();
		} catch ( ApiUsageException $e ) {
			throw new ApiError( $e->getStatusValue()->getMessages()[0]->getKey() );
		} catch ( Throwable $e ) { // a wiki answers internal_api_error
			throw new ApiError( self::text( $e ) );
		}
		return $main;
	}

	public static function text( Throwable $e ): string {
		return get_class( $e ) . ': ' . $e->getMessage() . ' at ' . basename( $e->getFile() ) . ':' . $e->getLine();
	}

	public function ask( array $params ): object {
		return self::sent( $this->run( $params )->getResult() );
	}

	public function list( string $name, ?ApiMain $main = null ): ApiQueryBase {
		$main ??= $this->run( [ 'action' => 'query' ] );
		return $main->getModuleManager()->getModule( 'query' )->getModuleManager()->getModule( $name, 'list' )
			?? throw new RuntimeException( "MediaWiki has no list $name" );
	}

	/** What the API sends for a result, read back from its JSON. */
	public static function sent( ApiResult $result ): mixed {
		$data = $result->getResultData( null, self::TRANSFORM );
		return json_decode( json_encode( $data, JSON_PRESERVE_ZERO_FRACTION | JSON_THROW_ON_ERROR ) );
	}
}

/** A list module as the tool needs it: its prefix, the prop values this reader may ask for, its defaults. */
class ListModule {
	public readonly string $prefix;
	/** @var string[] empty for a module without a prop parameter */
	public readonly array $props;
	/** @var string[] */
	public readonly array $defaults;
	/** @var string[] the prop values that this reader may not ask for */
	public readonly array $refused;

	/** @param array<string,string[]> $refused the prop values that a reader may not ask for, by reader */
	public function __construct(
		public readonly Api $api, public readonly string $name, string $reader, array $refused
	) {
		$module = $api->list( $name );
		$this->prefix = $module->getModulePrefix();
		$prop = $module->getAllowedParams()['prop'] ?? [];
		$this->refused = $refused[$reader] ?? [];
		$this->props = array_values( array_diff( $prop[ParamValidator::PARAM_TYPE] ?? [], $this->refused ) );
		$this->defaults = array_filter( explode( '|', $prop[ParamValidator::PARAM_DEFAULT] ?? '' ) );
	}

	/** The parameters of a request for these prop values, null for all of them. */
	public function params( ?array $props, array $more ): array {
		$asked = $this->props === [] ? [] : [ "{$this->prefix}prop" => implode( '|', $props ?? $this->props ) ];
		return [ 'action' => 'query', 'list' => $this->name ] + $asked + $more;
	}
}

/** The method of a module that makes one row of the answer, called with a row of the query. */
class RowMethod {
	private readonly object $module;
	private readonly ReflectionMethod $method;

	/** The module's own `execute` sets its properties, by a request for these prop values. */
	public function __construct( ListModule $module, string $method, ?array $props, array $more ) {
		$main = $module->api->run( $module->params( $props, $more + [ "{$module->prefix}limit" => 1 ] ) );
		$this->module = $module->api->list( $module->name, $main );
		$this->method = new ReflectionMethod( $this->module, $method );
	}

	/** Sets what `execute` computes for all rows together. */
	public function set( string $property, mixed $value ): void {
		( new ReflectionProperty( $this->module, $property ) )->setValue( $this->module, $value );
	}

	/** The row as the API sends it. */
	public function row( stdClass $row ): object {
		$result = new ApiResult( false );
		$result->addValue( [ 'rows' ], null, $this->method->invoke( $this->module, $row ) );
		$result->addIndexedTagName( [ 'rows' ], 'row' );
		return Api::sent( $result )->rows[0];
	}
}
