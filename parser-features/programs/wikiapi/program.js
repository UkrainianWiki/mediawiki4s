'use strict';
// The probes of runs.py with wikiapi and its library CeJS: see ../README.md. It asks a wiki for the
// templates of a page, which is the adapter's api.js here.

const readline = require('node:readline');
const {Wiki, serve} = require('./api.js');

// The library writes its log to stdout, some of it without an end of the line.
const write = process.stdout.write.bind(process.stdout);
process.stdout.write = process.stderr.write.bind(process.stderr);
const say = value => write(`${JSON.stringify(value)}\n`);

const Wikiapi = require('wikiapi');
const parser = globalThis.CeL.wiki;

/** The parser has no such call in the page, which is its answer and no fault of the program. */
class NotFound extends Error {}

/** A wiki with nothing but the names that the pages of the probes use. */
const SITE = {query: {
	general: {sitename: 'Wiki', lang: 'uk', case: 'first-letter', linktrail: '/^([a-z]+)(.*)$/sD',
		magiclinks: {}, fallback: [{code: 'en'}], server: 'https://wiki.example.org',
		articlepath: '/wiki/$1', script: '/w/index.php'},
	namespaces: Object.fromEntries([
		[0, '', ''], [6, 'Файл', 'File'], [10, 'Шаблон', 'Template'], [14, 'Категорія', 'Category'],
	].map(([id, name, canonical]) => [id, {id, name, canonical, case: 'first-letter'}])),
	namespacealiases: [], specialpagealiases: [], functionhooks: [], variables: [], protocols: [],
	magicwords: [{name: 'redirect', aliases: ['#REDIRECT'], 'case-sensitive': false}],
	interwikimap: [], extensiontags: ['<nowiki>', '<pre>', '<ref>', '<references>'],
}};

const parse = text => parser.parser(text).parse();

const callOf = (page, {call}) => {
	let found;
	page.each('template', token => {
		found ??= token.name === call ? token : undefined;
	});
	if (!found) {
		throw new NotFound('the parser found no such call');
	}
	return found;
};

const read = asked => {
	const value = callOf(parse(asked.text), asked).parameters[asked.name];
	return value === undefined ? null : String(value);
};

const change = asked => {
	const page = parse(asked.text), {replace_parameter: replace} = parser.parse;
	const removed = (asked.remove ?? []).map(name => [name, replace.KEY_remove_parameter]);
	replace(callOf(page, asked), {...asked.set, ...Object.fromEntries(removed)},
		{value_only: removed.length === 0, force_add: true, append_key_value: true});
	return String(page);
};

/** The parser's tokens by the kinds of the probes, with their names. */
const NAMED = {
	transclusion: token => ['template', token.name],
	parameter: token => ['parameter', String(token[0])],
	tag: token => ['tag', token.tag],
	tag_single: token => ['tag', token.tag],
	comment: () => ['comment', null],
	section_title: token => ['heading', String(token.level)],
	link: token => ['link', String(token[0])],
	table: () => ['table', null],
	bold: () => ['bold', null],
};

const tree = ({text}) => {
	const walk = token => token.filter(Array.isArray).flatMap(part => {
		const children = walk(part);
		if (!Object.hasOwn(NAMED, part.type)) {
			return children;
		}
		const [kind, name] = NAMED[part.type](part);
		return [{kind, name, children}];
	});
	return walk(parse(text));
};

let wiki, address;

/** The page with its templates put in. */
const expanded = async ({text, title, pages}) => {
	wiki.take(pages);
	const options = new Wikiapi(address).append_session_to_options({on_page_title: title});
	options.session.set_language(SITE.query.general.lang);
	await new Promise(resolve => {
		options.session.siteinfo(resolve);
	});
	return parse(String(await parser.expand_transclusion(text, options)));
};

/** The words of some parts of a page, without the tables or lists in them. */
const wordsOf = (parts, kind) => parser.wikitext_to_plain_text(
	parts.filter(part => part.type !== kind).map(String).join('')).trim();

const tables = async asked => {
	const found = [];
	(await expanded(asked)).each('table', table => {
		found.push(parser.table_to_array(table, {cell_processor: cell => wordsOf(cell, 'table')}));
	});
	return found;
};

const KINDS = {'*': () => 'ul', '#': () => 'ol', d: item => item.is_term ? 'dt' : 'dd'};

const lists = async asked => {
	const walk = (token, level) => token.filter(Array.isArray).flatMap(part => {
		if (part.type !== 'list') {
			return walk(part, level);
		}
		return part.flatMap(item => [
			[KINDS[part.list_type](item), level + 1, wordsOf(item, 'list')], ...walk(item, level + 1),
		]);
	});
	return walk(await expanded(asked), 0);
};

const ROWS = {
	tree: ['tree', tree], tables: ['tables', tables], lists: ['lists', lists],
	read: ['value', read], change: ['text', change], stays: ['text', change],
};

/** Whether this program threw, and not the parser. */
const isOurs = error => {
	const [first] = String(error?.stack).split('\n').filter(line => /^\s+at .*\//u.test(line));
	return !(error instanceof NotFound)
		&& Boolean(first?.includes(`${__filename}:`) || first?.includes('/parser/api.js'));
};

const main = async () => {
	let fail;
	// It throws some of its errors where nobody waits for them.
	process.on('uncaughtException', error => fail?.(error));
	process.on('unhandledRejection', error => fail?.(error));
	for await (const line of readline.createInterface({input: process.stdin, crlfDelay: Infinity})) {
		if (!wiki) {
			wiki = new Wiki(SITE);
			address = await serve(wiki);
			say({ready: '1.20.0-55a7733'});
			continue;
		}
		const asked = JSON.parse(line);
		try {
			const [key, answered] = ROWS[asked.row];
			const thrown = new Promise((_, reject) => {
				fail = reject;
			});
			say({id: asked.id, [key]: await Promise.race([answered(asked), thrown])});
		} catch (error) {
			console.error(error);
			say({id: asked.id, failed: `${error?.name}: ${String(error?.message).slice(0, 200)}`,
				...isOurs(error) && {by: 'program'}});
		}
	}
	process.exit();
};

main();
