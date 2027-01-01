// The probes of runs.py with wtf_wikipedia: see ../README.md. It has sections of paragraphs,
// tables, lists and pictures, and in the text of each its links, bold words and templates.
import {NotFound, read, serve} from './wiki.mjs';

const nameOf = template => template.json('md').template;

const value = asked => {
	const call = read(asked).templates().find(template => nameOf(template) === asked.call);
	if (!call) {
		throw new NotFound('the parser found no such call');
	}
	return call.get(asked.name)?.wikitext() ?? null;
};

const element = (kind, name, children = []) => ({kind, name, children});

/** What stands in the values of a call. */
const inCall = call => Object.keys(call.json('md').data).map(key => call.get(key))
	.filter(Boolean).flatMap(inBlock);

const linksOf = one => one.links().filter(link => link.type() === 'internal')
	.map(link => element('link', link.page()));

/** What stands in a block of text. The parser gives a list of each kind, and no place of a link or
 * a call in the text. */
const inBlock = block => [
	...block.bolds().map(() => element('bold', null)),
	...block.templates().map(one => element('template', nameOf(one), inCall(one))),
	...block.references().map(one => element('tag', 'ref', inReference(one.json()))),
	...linksOf(block),
];

/** What stands in a text that the parser gives as data alone: that of a reference or a picture. */
const inData = ({bolds = [], links = []}) => [
	...bolds.map(() => element('bold', null)),
	...links.filter(({type}) => type === 'internal').map(({page}) => element('link', page)),
];

/** The texts in the fields of data. */
const textsOf = value => value === null || typeof value !== 'object' ? []
	: typeof value.text === 'string' ? [value] : Object.values(value).flatMap(textsOf);

/** A reference is a text, or a template of a source with some text beside it. */
const inReference = ({template, format, data}) => {
	const {inline, ...fields} = data ?? {};
	const inside = textsOf(fields).flatMap(inData);
	return [...format === 'template' ? [element('template', template, inside)] : inside,
		...textsOf(inline).flatMap(inData)];
};

const PARTS = {
	paragraph: part => [...part.sentences().flatMap(inBlock),
		...part.images().flatMap(one => inData(one.json()))],
	list: part => part.items().flatMap(inBlock),
	table: part => [element('table', null, part.cells().flatMap(inBlock))],
	template: part => [element('template', nameOf(part), inCall(part))],
	image: part => inData(part.json()),
};

const tree = asked => read(asked).sections().flatMap(section => {
	const kinds = section.order();
	return [
		...section.title() ? [element('heading', String(section.depth() + 2))] : [],
		...section.parts().flatMap((part, at) => PARTS[kinds[at]](part)),
	];
});

/** Its rows are of cells by the names of columns, and the row of names stands apart. `rows()` has
 * the words of a cell alone, and its data all that stands in it. */
const tables = asked => read(asked).tables().map(table => table.json('xl'))
	.map(({headers, rows}) => [headers, ...rows.map(row => Object.values(row))]
		.map(row => row.map(cell => cell.wiki)));

/** It tells neither the kind of a list nor how deep an item stands. */
const lists = asked => read(asked).lists().flatMap(list =>
	list.items().map(item => ['ul', 1, item.text()]));

/** The texts of a page and the lists in each, also in the cells of its tables and the values of its
 * calls. */
const blocksOf = asked => {
	const inPart = {
		paragraph: part => part.sentences(),
		list: part => part.items(),
		table: part => part.cells(),
		template: part => Object.keys(part.json('md').data ?? {}).map(key => part.get(key)),
		image: () => [],
	};
	return read(asked).sections().flatMap(section => {
		const kinds = section.order();
		return section.parts().flatMap((part, at) => inPart[kinds[at]](part));
	}).filter(Boolean);
};

/** An address without brackets is words to it. */
const weblinks = asked => blocksOf(asked).flatMap(block => block.links())
	.filter(link => link.type() === 'external').map(link => [link.href(), link.text() || null]);

/** Of each it tells where in the text it stands. */
const emphasis = asked => blocksOf(asked).flatMap(block => [
	...block.bolds().map(one => ['bold', one]), ...block.italics().map(one => ['italic', one]),
].sort(([, one], [, other]) => one.start - other.start || other.end - one.end))
	.map(([kind, {text}]) => [kind, text]);

const ROWS = {read: ['value', value], tree: ['tree', tree],
	tables: ['tables', tables], lists: ['lists', lists],
	weblinks: ['weblinks', weblinks], emphasis: ['emphasis', emphasis]};

serve(() => {}, asked => {
	if (!Object.hasOwn(ROWS, asked.row)) {
		return {cannot: asked.row};
	}
	const [key, answer] = ROWS[asked.row];
	return {[key]: answer(asked)};
}, 'program');
