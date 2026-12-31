<?php
// Loads the classes of ParseWiki as its composer.json says, and answers lines of JSON with lines.

const VERSION = '2.0-1c67b21';

spl_autoload_register(function ($name) {
    $own = 'WikiConnect\\ParseWiki\\';
    if (str_starts_with($name, $own)) {
        require __DIR__ . '/source/src/' . strtr(substr($name, strlen($own)), '\\', '/') . '.php';
    }
});

/** The parser has no such call in the page, which is its answer and no fault of ours. */
class NotFound extends Exception {
}

/** Answers each line by `$answer`, a function of the case; `$ready` is told the first line. */
function serve(callable $ready, callable $answer, string $us): void {
    $out = fopen('php://stdout', 'w');
    $say = fn($value) => fwrite($out, json_encode(
        $value, JSON_UNESCAPED_UNICODE | JSON_INVALID_UTF8_SUBSTITUTE) . "\n");
    set_error_handler(function ($level, $message, $file, $line) {
        throw new ErrorException($message, 0, $level, $file, $line);
    }, E_ALL & ~E_DEPRECATED);
    $ready(json_decode(fgets(STDIN), true));
    $say(['ready' => VERSION]);
    while (($line = fgets(STDIN)) !== false) {
        $case = json_decode($line, true);
        try {
            $said = $answer($case);
        } catch (Throwable $error) {
            fwrite(STDERR, "$error\n");
            $ours = !$error instanceof NotFound && !str_contains($error->getFile(), '/source/');
            $said = ['failed' => get_class($error) . ': ' . $error->getMessage()]
                + ($ours ? ['by' => $us] : []);
        }
        $say(['id' => $case['id']] + $said);
    }
}
