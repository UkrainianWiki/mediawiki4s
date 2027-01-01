<?php
// Saves items and properties of Wikidata in the throw-away wiki of scripts/wikitext-truth.sh, under
// their own numbers. Run with maintenance/run.php. Stdin has {"entities":[…]}, each as
// `wbgetentities` writes it with `formatversion=2`, and may have "order", the text of the page with the
// order of properties; a redirect is {"id":"Q5","redirect":"Q6"}, and one
// that the wiki said is missing, {"id":…,"missing":…}, is passed over. What is of a type that this
// wiki lacks, such as a table of Commons, is left out: LEFT_OUT gets the number of values by type.

use MediaWiki\User\User;
use Wikibase\DataModel\Entity\EntityRedirect;
use Wikibase\Repo\WikibaseRepo;

require_once '/var/www/html/maintenance/Maintenance.php';

class Items extends Maintenance {
    private const LEFT_OUT = '/tmp/left-out.json';
    private const SHOWN = 10;

    private $types;
    private $leftOut = [];
    private $named = [];

    public function execute() {
        $this->types = array_fill_keys(WikibaseRepo::getDataTypeFactory()->getTypeIds(), true);
        $entities = [];
        while (($line = fgets(STDIN)) !== false) {
            $given = json_decode($line, true, 64, JSON_THROW_ON_ERROR);
            array_push($entities, ...$given['entities']);
            $this->saveOrder($given['order'] ?? null);
        }
        // One that is there twice, as when a redirect and its target were asked for, is saved once.
        $entities = array_column($entities, null, 'id');
        $entities = array_filter($entities, static fn($one) => !isset($one['missing']));
        $user = User::newSystemUser('ExampleBot', ['steal' => true]);
        $store = WikibaseRepo::getEntityStore();
        $deserializer = WikibaseRepo::getAllTypesEntityDeserializer();
        $ids = WikibaseRepo::getEntityIdParser();
        // A statement is saved only when its property is there, and a redirect when its item is.
        foreach (['property', 'item'] as $type) {
            foreach ($entities as $one) {
                if (isset($one['redirect']) || $one['type'] !== $type
                    || ($type === 'property' && !$this->has($one['datatype']))) {
                    continue;
                }
                $one['claims'] = $this->known($one['claims'] ?? []);
                $store->saveEntity($deserializer->deserialize($one), 'x', $user, EDIT_NEW);
            }
        }
        foreach ($entities as $one) {
            if (isset($one['redirect'])) {
                $id = $ids->parse($one['id']);
                $store->saveEntity(new Wikibase\DataModel\Entity\Item($id), 'x', $user, EDIT_NEW);
                $to = new EntityRedirect($id, $ids->parse($one['redirect']));
                $store->saveRedirect($to, 'x', $user, EDIT_UPDATE);
            }
        }
        $absent = array_diff_key($this->named, $entities);
        if ($absent) {
            $some = implode(', ', array_slice(array_keys($absent), 0, self::SHOWN));
            fwrite(STDERR, count($absent) . " properties are named and not there, such as $some\n");
        }
        file_put_contents(self::LEFT_OUT, json_encode((object)$this->leftOut));
    }

    // The wiki's own order of properties, one for all pages.
    private function saveOrder($text) {
        if ($text === null) {
            return;
        }
        $services = $this->getServiceContainer();
        $title = $services->getTitleFactory()->makeTitle(NS_MEDIAWIKI, 'Wikibase-SortedProperties');
        $page = $services->getWikiPageFactory()->newFromTitle($title);
        $user = User::newSystemUser('ExampleBot', ['steal' => true]);
        $content = new MediaWiki\Content\WikitextContent($text);
        $status = $page->doUserEditContent($content, $user, 'x');
        if (!$status->isOK()) {
            $this->fatalError('the order of properties could not be saved');
        }
    }

    private function has($type) {
        return isset($this->types[$type]);
    }

    // The statements without the values of types that the wiki lacks.
    private function known($claims) {
        foreach ($claims as $property => $statements) {
            foreach ($statements as $n => $statement) {
                if (!$this->isKnown($statement['mainsnak'])) {
                    unset($statements[$n]);
                    continue;
                }
                $statements[$n]['qualifiers'] = $this->snaks($statement['qualifiers'] ?? []);
                foreach ($statement['references'] ?? [] as $at => $reference) {
                    $statements[$n]['references'][$at]['snaks'] = $this->snaks($reference['snaks']);
                }
            }
            $claims[$property] = array_values($statements);
        }
        return array_filter($claims);
    }

    private function snaks($byProperty) {
        $known = array_map(
            fn($snaks) => array_values(array_filter($snaks, fn($snak) => $this->isKnown($snak))),
            $byProperty
        );
        return array_filter($known);
    }

    private function isKnown($snak) {
        $type = $snak['datatype'] ?? null;
        $isKnown = $type === null || $this->has($type);
        if ($isKnown) {
            $this->named[$snak['property']] = true;
        } else {
            $this->leftOut[$type] = ($this->leftOut[$type] ?? 0) + 1;
        }
        return $isKnown;
    }
}

$maintClass = Items::class;
