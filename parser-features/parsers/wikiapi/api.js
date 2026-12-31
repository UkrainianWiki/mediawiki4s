'use strict';

/**
 * The wiki of a case as an API like MediaWiki's, at an address of the container itself: wikiapi
 * asks a wiki for its settings and pages, and has no other place for them. It answers what it asks,
 * in the older form of the answers (`formatversion=1`), which wikiapi reads.
 */

const http = require('node:http');

const SITE_PARTS = ['general', 'namespaces', 'namespacealiases', 'specialpagealiases', 'magicwords',
	'functionhooks', 'variables', 'interwikimap', 'extensiontags', 'protocols', 'languages',
	'statistics'];
/** What the API says of its own modules: their parameters with the values that each may have. */
const MODULES = {
	query: {
		prop: ['revisions', 'redirects', 'info'], list: ['allpages'], meta: ['siteinfo'],
		titles: 'string', redirects: 'boolean',
	},
	'query+siteinfo': {prop: SITE_PARTS},
	'query+revisions': {
		prop: ['ids', 'timestamp', 'content'], slots: ['main', '*'], limit: 'limit',
	},
	'query+redirects': {prop: ['pageid', 'title', 'fragment'], limit: 'limit'},
};

const upperFirst = text => text.replace(/^./u, letter => letter.toUpperCase());

/** The newer form as the older one has it: true is an empty text, false is left out. */
const older = value => Object.fromEntries(Object.entries(value)
	.filter(([, one]) => one !== false)
	.map(([key, one]) => [key, one === true ? '' : one]));

class Wiki {
	constructor(site) {
		const {query} = site;
		this.numbers = new Map();
		this.names = new Map();
		for (const one of Object.values(query.namespaces)) {
			this.names.set(one.id, one.name);
			for (const name of [one.name, one.canonical ?? '']) {
				this.numbers.set(name.toLowerCase(), one.id);
			}
		}
		for (const {id, alias} of query.namespacealiases) {
			this.numbers.set(alias.toLowerCase(), id);
		}
		const words = query.magicwords.find(({name}) => name === 'redirect').aliases;
		this.redirect = new RegExp(`^\\s*(?:${words.join('|')})\\s*:?\\s*\\[\\[([^\\]|]*)`, 'iu');
		this.info = {
			...query,
			general: {...older(query.general), magiclinks: older(query.general.magiclinks)},
			namespaces: Object.fromEntries(Object.entries(query.namespaces)
				.map(([id, {name, ...rest}]) => [id, {...older(rest), '*': name}])),
			namespacealiases: query.namespacealiases.map(({id, alias}) => ({id, '*': alias})),
			magicwords: query.magicwords.map(older),
			interwikimap: query.interwikimap.map(older),
			languages: query.interwikimap.filter(({language}) => language)
				.map(({prefix, language}) => ({code: prefix, '*': language})),
		};
		this.pages = new Map();
	}

	/** The namespace of a title and the title as the wiki writes it. */
	title(text) {
		const [, prefix, rest] = /^([^:]*):(.*)$/su.exec(text) ?? [];
		const ns = prefix === undefined ? undefined
			: this.numbers.get(prefix.replaceAll('_', ' ').trim().toLowerCase());
		const name = upperFirst((ns === undefined ? text : rest).replaceAll('_', ' ').trim());
		return {ns: ns ?? 0, title: ns ? `${this.names.get(ns)}:${name}` : name};
	}

	/** The pages of a case, which are all that the wiki has, and its numbers where they are known. */
	take(pages, statistics) {
		this.statistics = statistics;
		this.missing = new Set();
		this.pages = new Map(Object.entries(pages)
			.map(([title, text], at) => [this.title(title).title, {pageid: at + 1, text}]));
	}

	/** A page by its title, and where it leads. */
	query(titles, follow) {
		const found = {pages: {}};
		const asked = titles.map(text => ({text, ...this.title(text)}));
		const other = asked.filter(({text, title}) => text !== title);
		if (other.length > 0) {
			found.normalized = other.map(({text, title}) => ({from: text, to: title}));
		}
		for (const [at, one] of asked.entries()) {
			let {ns, title} = one;
			const [, target] = this.redirect.exec(this.pages.get(title)?.text ?? '') ?? [];
			if (follow && target !== undefined) {
				const to = this.title(target);
				(found.redirects ??= []).push({from: title, to: to.title});
				({ns, title} = to);
			}
			const page = this.pages.get(title);
			if (!page) {
				this.missing.add(title.replace(/^[^:]*:/u, ''));
			}
			found.pages[page?.pageid ?? -at - 1] = page
				? {pageid: page.pageid, ns, title, revisions: [{
					revid: page.pageid, parentid: 0, timestamp: '2026-01-02T03:04:05Z',
					slots: {main: {
						contentmodel: 'wikitext', contentformat: 'text/x-wiki', '*': page.text,
					}},
				}]}
				: {ns, title, missing: ''};
		}
		return found;
	}

	answer(asked) {
		if (asked.get('action') === 'paraminfo') {
			const path = asked.get('modules');
			const parameters = Object.entries(MODULES[path] ?? {})
				.map(([name, type]) => ({name, type, ...path === 'query' && Array.isArray(type) && {
					limit: 50, submodules: Object.fromEntries(type.map(one => [one, `query+${one}`])),
				}}));
			return {paraminfo: {modules: [{name: path.split('+').at(-1), path, parameters}]}};
		}
		if (asked.get('meta') === 'siteinfo') {
			return {batchcomplete: '', query: {
				...this.info, ...this.statistics && {statistics: this.statistics},
			}};
		}
		if (asked.has('titles')) {
			return {batchcomplete: '',
				query: this.query(asked.get('titles').split('|'), asked.has('redirects'))};
		}
		return {batchcomplete: '', query: {}};
	}
}

/** Serves the wiki, and gives the address of its API. */
const serve = (wiki, seen = () => {}) => new Promise(resolve => {
	const server = http.createServer((request, response) => {
		let body = '';
		request.on('data', part => {
			body += part;
		});
		request.on('end', () => {
			const asked = new URLSearchParams(
				`${new URL(request.url, 'http://wiki').search.slice(1)}&${body}`);
			seen(asked);
			response.setHeader('content-type', 'application/json; charset=utf-8');
			response.end(JSON.stringify(wiki.answer(asked)));
		});
	});
	server.listen(0, '127.0.0.1',
		() => resolve(`http://127.0.0.1:${server.address().port}/w/api.php`));
});

module.exports = {Wiki, serve};
