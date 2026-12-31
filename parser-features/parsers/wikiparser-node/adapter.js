'use strict';
// Asks wikiparser-node our cases: a line of JSON in, a line of JSON out (see ../README.md).
const {spawn} = require('child_process');
const readline = require('readline');

const say = value => process.stdout.write(`${JSON.stringify(value)}\n`);

/** The wiki's functions by their aliases, as MediaWiki's extension CodeMirror tells them, from
 * which the parser makes its settings. The API does not tell which functions are called with `#`,
 * so that is as in the parser's own settings of the English Wikipedia, else with it. */
const functionSynonyms = ({magicwords, functionhooks, variables}, own) => {
	const plain = new Set(own.parserFunction.flatMap(names => Array.isArray(names)
		? [] : Object.entries(names).filter(([alias]) => !alias.startsWith('#')).map(([, id]) => id)));
	const hooks = new Set(functionhooks.map(id => id.toLowerCase()));
	const found = [{}, {}];
	for (const {name, aliases, 'case-sensitive': sensitive} of magicwords) {
		const id = name.toLowerCase();
		if (!hooks.has(id) && !variables.includes(name)) {
			continue;
		}
		const hash = hooks.has(id) && !plain.has(id) ? '#' : '';
		for (const alias of aliases) {
			const written = alias.replace(/:$/u, '');
			const called = written.startsWith('#') ? written : hash + written;
			found[sensitive ? 1 : 0][sensitive ? called : called.toLowerCase()] = id;
		}
	}
	return found;
};

/** What the extension CodeMirror of the wiki would tell. */
const codeMirror = (query, own) => {
	const switches = [{}, {}];
	for (const {name, aliases, 'case-sensitive': sensitive} of query.magicwords) {
		for (const alias of aliases.filter(one => /^__.+__$/u.test(one))) {
			switches[sensitive ? 1 : 0][sensitive ? alias : alias.toLowerCase()] = name;
		}
	}
	return {
		tags: Object.fromEntries(query.extensiontags.map(tag => [tag.slice(1, -1), true])),
		tagModes: {},
		urlProtocols: query.protocols.join('|'),
		functionSynonyms: functionSynonyms(query, own),
		doubleUnderscore: switches,
	};
};

/** The parser's settings, made by its own code, which would ask the wiki's API. That code keeps the
 * English names of namespaces to write; the parser takes the wiki's own too, so it gets them. */
const settings = async query => {
	const {default: fromApi} = require('wikiparser-node/dist/util/config.js');
	const own = require('wikiparser-node/config/enwiki.json');
	const {fetch} = globalThis;
	globalThis.fetch = async () => ({json: async () => ({query})});
	try {
		const made = await fromApi(
			structuredClone(require('wikiparser-node/config/minimum.json')), codeMirror(query, own),
			query.general.server,
		);
		const written = Object.values(query.namespaces).map(({id, name}) => [id, name]);
		return {
			...made,
			namespaces: {...made.namespaces, ...Object.fromEntries(written)},
			interwiki: query.interwikimap.map(({prefix}) => prefix),
		};
	} finally {
		globalThis.fetch = fetch;
	}
};

/** The names of functions and variables that the parser itself says it does not support. */
const unsupported = (query, config) => {
	const {expandMagicWord} = require('wikiparser-node/dist/render/magicWords.js');
	return [...query.functionhooks, ...query.variables].filter(name => {
		try {
			expandMagicWord(name.toLowerCase(), ['1', '1', '1'], 'Example', config);
			return false;
		} catch (error) {
			return error instanceof RangeError && error.message.startsWith('Unsupported magic word');
		}
	});
};

/** The names of the calls that the parser comes to while it expands a page, since the set was last
 * cleared. It looks each up among the functions that a program added (here none) before it goes to
 * its own table, so that is where they are heard. `int` it works out earlier. */
const reachedCalls = () => {
	const {functionHooks} = require('wikiparser-node/dist/util/constants.js');
	const reached = new Set();
	const get = functionHooks.get.bind(functionHooks);
	functionHooks.get = name => {
		reached.add(name.toLowerCase());
		return get(name);
	};
	return reached;
};

const instant = time => new Date(time.replace(
	/^(\d{4})(\d\d)(\d\d)(\d\d)(\d\d)(\d\d)$/u, '$1-$2-$3T$4:$5:$6Z'));

// Whether this adapter threw, and not the parser: the first code of a file that is not Node's own.
const isOurs = error => {
	const [first] = String(error.stack).split('\n').filter(line => /^\s+at .*\//u.test(line));
	return Boolean(first?.includes(`${__filename}:`));
};

/** The places of a text in characters: the parser counts units of UTF-16. */
const characters = text => {
	const places = [];
	let at = 0;
	for (const one of text) {
		places.push(...new Array(one.length).fill(at++));
	}
	return unit => places[unit] ?? at;
};

/** The parser's tokens as elements of the cases about trees. */
const ELEMENTS = {
	template: token => ({
		kind: 'template', name: String(token.firstChild),
		args: token.getAllArgs().map(arg => ({
			name: arg.anon ? arg.name : String(arg.firstChild), value: String(arg.lastChild),
			place: arg.anon,
		})),
	}),
	arg: ({childNodes: [name, value]}) =>
		({kind: 'parameter', name: String(name), default: value ? String(value) : null}),
	ext: token => ({
		kind: 'tag', name: token.name, content: token.selfClosing ? null : String(token.lastChild),
	}),
	comment: () => ({kind: 'comment'}),
	heading: token => ({kind: 'heading', level: token.level, title: String(token.firstChild)}),
	include: () => ({kind: 'includeonly'}),
	link: token => ({kind: 'link', target: String(token.firstChild)}),
	file: token => ({kind: 'file', target: String(token.firstChild)}),
	category: token => ({kind: 'category', target: String(token.firstChild)}),
};
/** What other pages do not get, and what they get alone, stand in the page as they read it. */
const TRANSCLUDED = {
	include: token => token.name === 'noinclude' ? {kind: 'noinclude'} : undefined,
	onlyinclude: () => ({kind: 'onlyinclude'}),
};

/** The elements of a page that `kinds` make of its tokens. */
const elements = (page, kinds, place) => {
	const found = [];
	const walk = token => {
		for (const child of token.childNodes) {
			if (child.type !== 'text') {
				const element = Object.hasOwn(kinds, child.type) ? kinds[child.type](child) : undefined;
				if (element) {
					const start = child.getAbsoluteIndex();
					found.push({...element, at: [place(start), place(start + String(child).length)]});
				}
				walk(child);
			}
		}
	};
	walk(page);
	return found;
};

/** The answer to a case about trees. The parser has a link to another language as any other link. */
const tree = (Parser, config, {id, text, title}) => {
	const [viewed, transcluded] = [false, true]
		.map(include => Parser.parse(text, include, undefined, config, title));
	const place = characters(text);
	return {
		id, back: String(viewed) === text, lacks: ['language'],
		tree: [...elements(viewed, ELEMENTS, place), ...elements(transcluded, TRANSCLUDED, place)],
	};
};

const answer = async lines => {
	const Parser = require('wikiparser-node');
	const {version} = require('wikiparser-node/package.json');
	const reached = reachedCalls();
	let config, lacking, messages;
	for await (const line of lines) {
		const asked = JSON.parse(line);
		if (asked.site) {
			const {query, time} = asked.site;
			config = await settings(query);
			Parser.config = config;
			Parser.warning = false;
			Parser.now = instant(time);
			lacking = unsupported(query, config);
			messages = Object.entries(asked.site.messages)
				.map(([key, text]) => [`MediaWiki:${key}`, text]);
			say({ready: version});
			continue;
		}
		try {
			Parser.templates.clear();
			Parser.redirects.clear();
			for (const [title, text] of [...messages, ...Object.entries(asked.pages)]) {
				Parser.templates.set(title, text);
				const [first] = Parser.parse(text, true, 1).childNodes;
				if (first?.type === 'redirect') {
					Parser.redirects.set(title, first.lastChild.getTitle().getTitle());
				}
			}
			if (asked.want === 'tree') {
				say(tree(Parser, config, asked));
				continue;
			}
			const page = Parser.parse(asked.text, false, undefined, config, asked.title);
			if (asked.want === 'html') {
				// Without the list of the page's categories, which in MediaWiki is the skin's.
				say({id: asked.id, html: page.toHtml({cats: false})});
				continue;
			}
			reached.clear();
			const text = page.expand().toString();
			say({id: asked.id, text, lacks: lacking.filter(name => reached.has(name.toLowerCase()))});
		} catch (error) {
			say({
				id: asked.id, failed: error.name, told: [String(error.message).slice(0, 200)],
				...isOurs(error) && {by: 'adapter'},
			});
		}
	}
};

const main = async () => {
	const lines = readline.createInterface({input: process.stdin, crlfDelay: Infinity});
	if (process.env.PARSER_LANGUAGE) {
		await answer(lines);
		return;
	}
	// The language and the time zone of Node are those that it is started with, so the first line,
	// which tells them, is read here and all lines are passed on.
	let child;
	for await (const line of lines) {
		if (!child) {
			const {query, zone} = JSON.parse(line).site, {lang} = query.general;
			child = spawn(process.execPath, [...process.execArgv, __filename], {
				env: {...process.env, PARSER_LANGUAGE: lang, LC_ALL: lang, TZ: zone},
				stdio: ['pipe', 'inherit', 'inherit'],
			});
			child.on('exit', (code, signal) => process.exit(code ?? (signal ? 1 : 0)));
		}
		child.stdin.write(`${line}\n`);
	}
	child?.stdin.end();
};

main();
