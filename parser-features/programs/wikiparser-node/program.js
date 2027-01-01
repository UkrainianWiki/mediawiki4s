'use strict';
// The probes of runs.py with wikiparser-node: see ../README.md.
const readline = require('readline');
const Parser = require('wikiparser-node');
const {version} = require('wikiparser-node/package.json');

const say = value => process.stdout.write(`${JSON.stringify(value)}\n`);

/** The parser has no such call in the page, which is its answer and no fault of the program. */
class NotFound extends Error {}

const callOf = (page, {call}) => {
	const found = page.querySelector(`template#Template:${call.replaceAll(' ', '_')}`);
	if (!found) {
		throw new NotFound('the parser found no such call');
	}
	return found;
};

const change = asked => {
	const page = Parser.parse(asked.text), call = callOf(page, asked);
	for (const [name, value] of Object.entries(asked.set ?? {})) {
		const argument = call.getArg(name);
		if (argument) {
			// The value in the tree has the blanks around it, so the new one gets them too.
			const [, before, after] = /^(\s*)[^]*?(\s*)$/u.exec(String(argument.lastChild));
			argument.setValue(before + value + after);
		} else {
			call.setValue(name, value);
		}
	}
	for (const name of asked.remove ?? []) {
		call.removeArg(name);
	}
	return String(page);
};

// The tree: an element, the place of its beginning and that of its end.
const NAMED = {
	template: token => ['template', token.name.replace(/^Template:/u, '')],
	arg: token => ['parameter', token.name],
	ext: token => ['tag', token.name],
	comment: () => ['comment', null],
	heading: token => ['heading', String(token.level)],
	link: token => ['link', String(token.firstChild)],
	table: () => ['table', null],
};

/** The parser has bold text as a pair of marks, and tells the range between them. */
const elementsOf = page => {
	const found = [];
	const walk = token => {
		for (const child of token.childNodes) {
			if (child.type === 'text') {
				continue;
			}
			if (Object.hasOwn(NAMED, child.type)) {
				const [kind, name] = NAMED[child.type](child), start = child.getAbsoluteIndex();
				found.push({kind, name, children: [], start, end: start + String(child).length});
			} else if (child.type === 'quote' && child.bold && !child.closing.bold) {
				const range = child.getRange('bold');
				if (range) {
					found.push({
						kind: 'bold', name: null, children: [],
						start: range.getStartIndex(), end: range.getEndIndex(),
					});
				}
			}
			walk(child);
		}
	};
	walk(page);
	return found.sort((one, other) => one.start - other.start || other.end - one.end);
};

const tree = ({text}) => {
	const top = [], open = [];
	for (const {start, end, ...element} of elementsOf(Parser.parse(text))) {
		while (open.length > 0 && open.at(-1).end <= start) {
			open.pop();
		}
		(open.at(-1)?.children ?? top).push(element);
		open.push({end, children: element.children});
	}
	return top;
};

/** The pairs of HTML's tags with one of these names, each with the range between them. */
const pairs = (page, ...names) => page.querySelectorAll('html')
	.filter(tag => !tag.closing && names.includes(tag.name))
	.flatMap(tag => {
		const range = tag.getRange();
		return range ? [{
			name: tag.name, nodes: range.childNodes,
			start: range.getStartIndex(), end: range.getEndIndex(),
		}] : [];
	});

const isIn = (one, other) => one !== other && other.start <= one.start && one.end <= other.end;

/** The innermost of these pairs that one stands in. */
const around = (one, some) => some.findLast(other => isIn(one, other));

/** The text of a pair without what stands in pairs inside of it. */
const own = (one, inside) => one.nodes.filter(node => {
	const start = node.getAbsoluteIndex();
	return !inside.some(other => isIn(other, one) && other.start - `<${other.name}>`.length <= start
		&& start <= other.end);
}).map(node => node.type === 'text' ? String(node) : node.text()).join('');

/** The page with its templates put in. */
const expanded = ({text, pages}) => {
	Parser.templates.clear();
	for (const [title, body] of Object.entries(pages)) {
		Parser.templates.set(`Template:${title.slice(title.indexOf(':') + 1)}`, body);
	}
	return Parser.parse(text).expand();
};

const tables = asked => {
	const page = expanded(asked), ofHtml = pairs(page, 'table');
	const rows = pairs(page, 'tr'), cells = pairs(page, 'td', 'th');
	return [
		...page.querySelectorAll('table').map(table => ({
			start: table.getAbsoluteIndex(),
			rows: table.getAllRows().map(row => row.childNodes
				.filter(cell => cell.type === 'td' && cell.subtype !== 'caption')
				.map(cell => cell.innerText)),
		})),
		...ofHtml.map(table => ({
			start: table.start,
			rows: rows.filter(row => around(row, ofHtml) === table).map(
				row => cells.filter(cell => around(cell, rows) === row).map(cell => own(cell, ofHtml)),
			),
		})),
	].sort((one, other) => one.start - other.start).map(table => table.rows);
};

const KINDS = {'*': 'ul', '#': 'ol', ';': 'dt', ':': 'dd'};

/** An item is the marks before it and the range that they lead; `:` in a line with `;` stands on
 * the level of that one. */
const lists = asked => {
	let level = 0;
	const page = expanded(asked), ofHtml = pairs(page, 'ul', 'ol');
	const items = pairs(page, 'li').map(item => ({
		start: item.start, item: [
			around(item, ofHtml)?.name ?? 'ul', ofHtml.filter(list => isIn(item, list)).length,
			own(item, ofHtml),
		],
	}));
	return [...items, ...page.querySelectorAll('list, dd').map(marks => {
		const written = String(marks).trim(), after = marks.type === 'dd' && marks.previousSibling
			&& !String(marks.previousSibling).endsWith('\n');
		level = after ? level : written.length;
		return {
			start: marks.getAbsoluteIndex(),
			item: [KINDS[written.at(-1)], level, marks.getRange().text()],
		};
	})].sort((one, other) => one.start - other.start).map(({item}) => item);
};

/** An address in brackets is a token with that of the address in it. */
const weblinks = asked => expanded(asked).querySelectorAll('ext-link, free-ext-link').map(
	link => link.type === 'ext-link' ? [link.link, link.childNodes[1]?.text() ?? null]
		: [link.link, null],
);

const tags = asked => expanded(asked).querySelectorAll('html').filter(tag => !tag.closing)
	.map(tag => [tag.name, tag.getAttrs()]);

/** As with the bold text of the tree, for both kinds; five marks that open both give two. */
const emphasis = asked => expanded(asked).querySelectorAll('quote').flatMap(
	mark => ['bold', 'italic'].filter(kind => mark[kind] && !mark.closing[kind])
		.map(kind => [kind, mark.getRange(kind)]),
)
	.filter(([, range]) => range).map(([kind, range]) => [kind, range.cloneContents().map(node =>
	node.type === 'text' ? String(node) : node.text()).join('')]);

const ROWS = {
	tree: ['tree', tree],
	tables: ['tables', tables],
	lists: ['lists', lists],
	weblinks: ['weblinks', weblinks],
	tags: ['tags', tags],
	emphasis: ['emphasis', emphasis],
	read: ['value', asked => callOf(Parser.parse(asked.text), asked).getValue(asked.name) ?? null],
	change: ['text', change],
	stays: ['text', change],
};

// Whether this program threw, and not the parser.
const isOurs = error => {
	const [first] = String(error.stack).split('\n').filter(line => /^\s+at .*\//u.test(line));
	return !(error instanceof NotFound) && Boolean(first?.includes(`${__filename}:`));
};

const main = async () => {
	Parser.config = 'enwiki';
	Parser.warning = false;
	let ready = false;
	for await (const line of readline.createInterface({input: process.stdin, crlfDelay: Infinity})) {
		if (!ready) {
			ready = true;
			say({ready: version});
			continue;
		}
		const asked = JSON.parse(line);
		try {
			const [key, answered] = ROWS[asked.row];
			say({id: asked.id, [key]: answered(asked)});
		} catch (error) {
			console.error(error);
			say({id: asked.id, failed: `${error.name}: ${String(error.message).slice(0, 200)}`,
				...isOurs(error) && {by: 'program'}});
		}
	}
};

main();
