<?php
// Prints the state machines of chemistry of the extension Math, whose source is the folder in
// the first argument: a line for each transition, in the order in which they are tried, with tabs
// between machine, state, pattern, actions (JSON: each its name and, where it has one, its option),
// the next state ("" when it stays) and "revisit" and "continue", where the transition has them.
// scripts/math-files.sh runs it.
use MediaWiki\Extension\Math\WikiTexVC\Mhchem\MhchemParser;
use MediaWiki\Extension\Math\WikiTexVC\Mhchem\MhchemStateMachines;

foreach (['Util', 'RegExp', 'Patterns', 'StateMachines', 'Texify', 'Parser'] as $name) {
    require "$argv[1]/src/WikiTexVC/Mhchem/Mhchem$name.php";
}
$machines = (new MhchemStateMachines(new MhchemParser()))->stateMachines;
foreach ($machines as $machine => $of) {
    // The whole of a text is only "tex" for a caller that the extension does not have.
    if ($machine === 'tex') {
        continue;
    }
    foreach ($of['transitions'] as $state => $transitions) {
        foreach ($transitions as ['pattern' => $pattern, 'task' => $task]) {
            $actions = array_map(static fn($action) => array_values($action), $task['action_']);
            $flags = array_filter([
                ($task['revisit'] ?? false) ? 'revisit' : '',
                ($task['toContinue'] ?? false) ? 'continue' : '',
            ]);
            echo implode("\t", [
                $machine, $state, $pattern, json_encode($actions, JSON_UNESCAPED_SLASHES),
                $task['nextState'] ?? '', implode(' ', $flags),
            ]), "\n";
        }
    }
}
