'use strict';

/**
 * Answers the cases of parser-features with wikiapi and CeJS, its library, by the protocol of
 * ../README.md. The wiki is an API in this process: see api.js.
 */

const readline = require('node:readline');
const {Wiki, serve} = require('./api.js');

const VERSION = '1.20.0-55a7733';
/** What `require('wikiapi')` puts there, with the parser. */
const LIBRARY = 'CeL';

// The library writes its log to stdout, some of it without an end of the line.
const write = process.stdout.write.bind(process.stdout);
process.stdout.write = process.stderr.write.bind(process.stderr);
const say = value => write(`${JSON.stringify(value)}\n`);

/** A word as it stands in a call: the title of a page has blanks where a word may have `_`. */
const wordOf = text => text.replace(/^#|:$/gu, '').replaceAll('_', ' ').trim().toLowerCase();

/** The names of the wiki's functions and variables by their words. */
const wordsOf = ({magicwords, functionhooks, variables}) => {
	const used = new Set([...functionhooks, ...variables]), words = new Map();
	for (const {name, aliases} of magicwords.filter(one => used.has(one.name))) {
		for (const alias of aliases) {
			words.set(wordOf(alias), name);
		}
	}
	return words;
};

/** The places of a text in characters: a string counts units of UTF-16. */
const characters = text => {
	const places = [];
	let at = 0;
	for (const one of text) {
		places.push(...new Array(one.length).fill(at++));
	}
	return unit => places[unit] ?? at;
};

const joined = nodes => nodes.map(String).join('');

/** An argument is `[name, '=', value]`, with blanks of its own, or `['', '', value]`. */
const argument = unit => {
	const [name, sign, ...value] = unit;
	const place = !String(sign).includes('=');
	return {name: place ? String(unit.key) : String(name).trim(), place,
		value: place ? joined(unit) : String(sign).replace(/^\s*=/u, '') + joined(value)};
};

const INCLUDES = new Set(['includeonly', 'noinclude', 'onlyinclude']);
const linked = kind => token => ({kind, target: String(token[0]) + String(token[1])});
const tag = content => token => INCLUDES.has(token.tag.toLowerCase())
	? {kind: token.tag.toLowerCase()}
	: {kind: 'tag', name: token.tag, content: content(token)};
/** The parser's tokens as elements of the cases about trees. */
const ELEMENTS = {
	transclusion: token => ({
		kind: 'template', name: String(token[0]), args: token.slice(1).map(argument),
	}),
	parameter: token => ({
		kind: 'parameter', name: String(token[0]),
		default: token.length > 1 ? String(token[1]) : null,
	}),
	tag: tag(token => String(token[1])),
	tag_single: tag(() => null),
	comment: () => ({kind: 'comment'}),
	section_title: token => ({kind: 'heading', level: token.level, title: joined(token)}),
	link: linked('link'),
	file: linked('file'),
	category: linked('category'),
};
/** The marks before the first part of a token, which may have the text of that part in them. */
const OPENING = {
	transclusion: () => 2, parameter: () => 3, link: () => 2, file: () => 2, category: () => 2,
	tag: token => token.tag.length + 1, tag_single: token => token.tag.length + 1,
	section_title: token => token.level,
};

/** The elements of a page. The parser tells no places: they are counted from the texts of its
 * tokens, whose parts stand one after another. */
const elements = (page, text) => {
	const found = [], place = characters(text);
	const walk = (token, start) => {
		const whole = String(token);
		let at = OPENING[token.type]?.(token) ?? 0;
		for (const part of [...token, ...token.postfix ? [token.postfix] : []]) {
			const written = String(part), here = whole.indexOf(written, at);
			if (here < 0) {
				throw new RangeError(`a part is not in its token: ${written}`);
			}
			if (Array.isArray(part)) {
				const element = Object.hasOwn(ELEMENTS, part.type) && ELEMENTS[part.type](part);
				if (element) {
					const from = start + here;
					found.push({...element, at: [place(from), place(from + written.length)]});
				}
				walk(part, start + here);
			}
			at = here + written.length;
		}
	};
	walk(page, 0);
	return found;
};

class Adapter {
	constructor(site) {
		this.wiki = new Wiki(site);
		this.words = wordsOf(site.query);
		this.language = site.query.general.lang;
	}

	async start() {
		this.address = await serve(this.wiki);
		this.Wikiapi = require('wikiapi');
		this.parser = globalThis[LIBRARY].wiki;
	}

	/** A session of its own for each case, since one keeps the pages that it has seen. */
	async options({title, pages, statistics}) {
		this.wiki.take(pages, statistics);
		const options = new this.Wikiapi(this.address).append_session_to_options({on_page_title: title});
		// The library takes the language from an address like uk.wikipedia.org, and not from the wiki.
		options.session.set_language(this.language);
		await new Promise(resolve => {
			options.session.siteinfo(resolve);
		});
		return options;
	}

	async text(asked) {
		const options = await this.options(asked);
		const page = await this.parser.expand_transclusion(asked.text, options);
		const lacks = new Set();
		const lack = name => {
			const own = this.words.get(wordOf(name.split(':')[0]));
			if (own) {
				lacks.add(own);
			}
		};
		// A function that it does not know stays in the page, or is asked for as a template.
		if (Array.isArray(page)) {
			this.parser.parser(String(page), options).parse()
				.each('magic_word_function', token => lack(token.name));
		}
		for (const title of this.wiki.missing) {
			lack(title);
		}
		return {text: String(page), lacks: [...lacks]};
	}

	async tree(asked) {
		const page = this.parser.parser(asked.text, await this.options(asked)).parse();
		// A link to another language is a link as any other.
		return {tree: elements(page, asked.text), back: String(page) === asked.text,
			lacks: ['language']};
	}
}

/** Whether the adapter threw, and not the parser: by the last file of ours or of another. */
const isOurs = error => {
	const [first] = String(error?.stack).split('\n').filter(line => /^\s+at .*\//u.test(line));
	return Boolean(first?.includes(`${__dirname}/a`));
};

const main = async () => {
	let adapter, fail;
	// It throws some of its errors where nobody waits for them.
	process.on('uncaughtException', error => fail?.(error));
	process.on('unhandledRejection', error => fail?.(error));
	for await (const line of readline.createInterface({input: process.stdin, crlfDelay: Infinity})) {
		const asked = JSON.parse(line);
		if (!adapter) {
			adapter = new Adapter(asked.site);
			await adapter.start();
			say({ready: VERSION});
			continue;
		}
		const {id, want} = asked;
		if (want === 'html') {
			say({id, cannot: want});
			continue;
		}
		try {
			const thrown = new Promise((_, reject) => {
				fail = reject;
			});
			say({id, ...await Promise.race([adapter[want](asked), thrown])});
		} catch (error) {
			console.error(error);
			say({id, failed: `${error?.name}: ${String(error?.message ?? error).slice(0, 200)}`,
				...isOurs(error) && {by: 'adapter'}});
		}
	}
	process.exit();
};

main();
