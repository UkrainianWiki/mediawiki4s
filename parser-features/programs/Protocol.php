<?php
// What the programs for MediaWiki's own parsers share: the lines that they are asked and answer by.
// See README.md.

use MediaWiki\Maintenance\Maintenance;

/** The parser has no such call in the page, which is its answer and no fault of the program. */
class NotFound extends Exception {
}

abstract class Protocol extends Maintenance {
    /** The answer to a page, or that the parser has nothing to call for it. */
    abstract protected function answer($case);

    public function execute() {
        // The parser may print; only answers go to where they are read from.
        $out = fopen('php://stdout', 'w');
        $program = (new ReflectionClass($this))->getFileName();
        fgets(STDIN);
        fwrite($out, json_encode(['ready' => MW_VERSION]) . "\n");
        while (($line = fgets(STDIN)) !== false) {
            $case = json_decode($line, true);
            try {
                $said = $this->answer($case);
            } catch (Throwable $error) {
                fwrite(STDERR, "$error\n");
                $said = ['failed' => get_class($error) . ': ' . $error->getMessage()]
                    + (!$error instanceof NotFound && $error->getFile() === $program
                        ? ['by' => 'program'] : []);
            }
            fwrite($out, json_encode(['id' => $case['id']] + $said, JSON_UNESCAPED_UNICODE) . "\n");
        }
    }

    protected static function element($kind, $name, $children) {
        return ['kind' => $kind, 'name' => $name, 'children' => $children];
    }
}
