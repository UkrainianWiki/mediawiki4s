// What the adapter and the program for react-wikitext share: the wiki's names as the parser takes
// them, a page with its templates put in, and lines of JSON (see ../README.md).
import {readFileSync} from 'node:fs';
import {createInterface} from 'node:readline';
import {MEDIAWIKI_CONFIG, createMediaWikiConfig} from 'react-wikitext/configs';
import {createWikitextCompiler} from 'react-wikitext/expand';
import {createWikiparser} from 'react-wikitext/parse';

const {version} = JSON.parse(readFileSync(
	new URL('./node_modules/react-wikitext/package.json', import.meta.url), 'utf8'));

/** Limits of a page as large as MediaWiki's own, in the place of those for a preview. */
const LIMITS = {maxSourceLength: 2_097_152, maxSyntaxNodes: 1_000_000, maxSemanticNodes: 1_000_000};
const BUDGET = {maxDepth: 100, maxInvocations: 100_000};

/** The letters of `linktrail`, such as `/^([a-zа-я]+)(.*)$/sD`, one by one. */
const trailOf = pattern => {
	const [, letters = ''] = /^\/\^\(\[(.*?)\]\+\)/u.exec(pattern) ?? [];
	const plain = letters.replace(/\\x\{([0-9a-f]+)\}/giu,
		(_, code) => String.fromCodePoint(Number.parseInt(code, 16)));
	return plain.replace(/(.)-(.)/gu, (_, from, until) => {
		const [first, last] = [from.codePointAt(0), until.codePointAt(0)];
		return Array.from({length: last - first + 1}, (__, at) => String.fromCodePoint(first + at))
			.join('');
	}).replace(/[^\p{L}\p{M}\p{N}]/gu, '');
};

/** The functions that are called without `#`, by the parser's own settings: the API of a wiki does
 * not tell which are. */
const PLAIN = new Set(MEDIAWIKI_CONFIG.parserFunction.slice(0, 2).flatMap(names =>
	Object.entries(names).filter(([alias]) => !alias.startsWith('#')).map(([, name]) => name)));

/** The parser's settings for a wiki, from what its API tells. */
const configOf = ({general, namespaces, namespacealiases, magicwords, extensiontags, functionhooks,
	variables, protocols}) => {
	const hooks = new Set(functionhooks.map(name => name.toLowerCase()));
	const words = new Set(variables.map(name => name.toLowerCase()));
	const functions = [{}, {}], switches = [{}, {}], images = {};
	let redirection = [];
	for (const {name, aliases, 'case-sensitive': sensitive} of magicwords) {
		const id = name.toLowerCase(), group = sensitive ? 1 : 0;
		const written = alias => sensitive ? alias : alias.toLowerCase();
		if (name === 'redirect') {
			redirection = aliases;
		}
		if (id.startsWith('img_')) {
			const option = id.slice('img_'.length).replace('_', '-');
			for (const alias of aliases) {
				images[alias] = option;
			}
		}
		for (const alias of aliases) {
			if (/^__.+__$/u.test(alias)) {
				switches[group][written(alias.slice(2, -2))] = sensitive ? name.toUpperCase() : id;
			} else if (hooks.has(id) || words.has(id)) {
				const bare = alias.replace(/:$/u, '');
				const hash = hooks.has(id) && !words.has(id) && !PLAIN.has(id) && !bare.startsWith('#');
				functions[group][written(hash ? `#${bare}` : bare)] = id;
			}
		}
	}
	const spaces = Object.values(namespaces);
	return createMediaWikiConfig({
		ext: extensiontags.map(tag => tag.slice(1, -1)),
		namespaces: Object.fromEntries(spaces.map(({id, name}) => [id, name])),
		nsid: Object.fromEntries([
			...spaces.flatMap(({id, name, canonical = name}) => [[canonical, id], [name, id]]),
			...namespacealiases.map(({id, alias}) => [alias, id]),
		].map(([name, id]) => [name.toLowerCase(), id])),
		functionHook: [...hooks],
		variable: [...words],
		parserFunction: [...functions, ...MEDIAWIKI_CONFIG.parserFunction.slice(2)],
		doubleUnderscore: [[], [], ...switches],
		protocol: protocols.join('|'),
		img: images,
		redirection,
		variants: (general.variants ?? []).map(({code}) => code),
		capitalLinks: general.case === 'first-letter',
		contentLanguage: general.lang,
		subpageNamespaces: spaces.filter(({subpages}) => subpages !== undefined && subpages !== false)
			.map(({id}) => id),
		linkTrail: trailOf(general.linktrail),
	});
};

/** The title as the parser asks for it. */
export const keyOf = title => title.replaceAll(' ', '_');

/** The page that a redirect leads to, by the parser itself. */
const targetOf = (parser, text) => {
	const [first] = parser.parse(text).ast.children;
	return first?.type === 'redirect' ? first.siteTitle?.name ?? first.target : undefined;
};

/** The page with its templates put in, as the parser's snapshot; `pages` are the templates and
 * messages by their titles. */
export const compiled = async (parser, {text, title, pages}) => {
	const known = new Map(Object.entries(pages).map(([name, value]) => [keyOf(name), value]));
	const get = asked => {
		const written = known.get(asked);
		const next = written === undefined ? undefined : targetOf(parser, written);
		const source = next === undefined ? written : known.get(keyOf(next)) ?? written;
		return source === undefined ? null : {title: asked, source};
	};
	const provider = {key: 'wiki', open: () => ({key: 'wiki', revision: '1', get})};
	const compiler = createWikitextCompiler({parser, provider});
	try {
		const {snapshot} = await compiler.compile({key: 'page', revision: '1', text},
			{pageName: title, parseOptions: LIMITS, budget: BUDGET});
		return snapshot;
	} finally {
		await compiler.dispose();
	}
};

/** The parser with the names of a wiki, or with its own ones, which are English. */
export const parserOf = query =>
	createWikiparser({defaults: LIMITS, ...query && {config: configOf(query)}});

/** The parser has no such call in the page, which is its answer and no fault of ours. */
export class NotFound extends Error {}

/** Whether our code threw, and not the parser: the first code of a file that is not Node's own. */
const isOurs = error => {
	const [first] = String(error.stack).split('\n').filter(line => /^\s+at .*\//u.test(line));
	return !(error instanceof NotFound) && Boolean(first) && !first.includes('/node_modules/');
};

/** Answers each line by `answer`, a function of the case; `start` is told the first line. */
export const serve = async (start, answer, us) => {
	const say = value => process.stdout.write(`${JSON.stringify(value)}\n`);
	let begun = false;
	for await (const line of createInterface({input: process.stdin, crlfDelay: Infinity})) {
		const asked = JSON.parse(line);
		if (!begun) {
			begun = true;
			start(asked);
			say({ready: version});
			continue;
		}
		try {
			say({id: asked.id, ...await answer(asked)});
		} catch (error) {
			console.error(error);
			say({id: asked.id, failed: `${error.name}: ${String(error.message).slice(0, 200)}`,
				...isOurs(error) && {by: us}});
		}
	}
};
