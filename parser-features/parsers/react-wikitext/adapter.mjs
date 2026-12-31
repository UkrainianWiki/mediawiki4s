// Asks react-wikitext our cases: a line of JSON in, a line of JSON out (see ../README.md).
import {createElement} from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import {prepareWikitext} from 'react-wikitext/hast';
import {WikitextView} from 'react-wikitext/view';
import {compiled, keyOf, parserOf, serve} from './wiki.mjs';

/** The one file that the wiki of the probes has. */
const EXAMPLE = 'Example.png';

let query, parser, messages;

const expanded = asked =>
	compiled(parser, {...asked, pages: {...messages, ...asked.pages}});

/** The names of the functions that the parser says it does not support, as the wiki has them. */
const lacking = ({graph, diagnostics}) => {
	const calls = new Map(graph.invocations.map(one => [one.id, one.name]));
	const names = new Map([...query.functionhooks, ...query.variables]
		.map(name => [name.toLowerCase(), name]));
	const said = diagnostics.filter(({code, message}) =>
		code === 'UNSUPPORTED_CALL' && message.startsWith('Parser function'));
	return [...new Set(said.map(one => names.get(calls.get(one.invocationId))).filter(Boolean))];
};

/** Addresses of pages and files, which the parser asks its caller for. */
const addressing = ({pages}) => {
	const {articlepath} = query.general;
	const known = new Set(Object.keys(pages).map(name => keyOf(name)));
	const path = title => articlepath.replace('$1', encodeURI(keyOf(title)));
	return {
		resolveLink: ({kind, target, page, fragment}, {node}) => {
			if (kind !== 'internal' || page === undefined) {
				return undefined;
			}
			const title = node?.siteTitle?.name ?? page.replace(/^:/u, '');
			return {href: `${path(title)}${fragment ? `#${fragment}` : ''}`,
				...!known.has(keyOf(title)) && !target.includes('//') && {exists: false}};
		},
		resolveImage: ({name, width, height}) => name === EXAMPLE
			? {src: 'https://upload.example.org/local/7/70/Example.png', width, height} : undefined,
	};
};

/** The HTML of a page. The list of its categories, which in MediaWiki is the skin's, is left out by
 * a component of ours, which the parser takes for any element. */
const html = async asked => {
	const prepared = prepareWikitext(await expanded(asked),
		{...addressing(asked), headingIdStrategy: 'mediawiki'});
	const components = {div: ({node, snapshot, semantic, origin, className, ...rest}) =>
		className?.split(' ').includes('catlinks') ? null : createElement('div', {className, ...rest})};
	return renderToStaticMarkup(createElement(WikitextView, {snapshot: prepared, components,
		lang: query.general.lang, dir: query.general.rtl ? 'rtl' : 'ltr'}));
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

/** What it does not tell apart: a link to another language is as any link, and `<noinclude>` and
 * `<onlyinclude>` are marks in its tree, without what stands between them. */
const LACKS = ['language', 'noinclude', 'onlyinclude'];

const childOf = (node, type) => node.children.find(child => child.type === type);

/** The elements of the parser's tree of syntax, each from `node` and `cut`, which gives the text of
 * a part of it. */
const ELEMENTS = {
	template: (node, cut) => ({
		kind: 'template', name: cut(childOf(node, 'template-name')),
		args: node.children.filter(({type}) => type === 'parameter').map(one => ({
			name: one.props.anon ? one.props.name : cut(childOf(one, 'parameter-key')),
			value: cut(childOf(one, 'parameter-value')), place: one.props.anon,
		})),
	}),
	arg: (node, cut) => {
		const value = childOf(node, 'arg-default');
		return {
			kind: 'parameter', name: cut(childOf(node, 'arg-name')), default: value ? cut(value) : null,
		};
	},
	ext: (node, cut) => ({
		kind: 'tag', name: node.props.name,
		content: node.props.selfClosing ? null : cut(childOf(node, 'ext-inner')),
	}),
	comment: () => ({kind: 'comment'}),
	heading: (node, cut) =>
		({kind: 'heading', level: node.props.level, title: cut(childOf(node, 'heading-title'))}),
	include: () => ({kind: 'includeonly'}),
	link: (node, cut) => ({kind: 'link', target: cut(childOf(node, 'link-target'))}),
	file: (node, cut) => ({kind: 'file', target: cut(childOf(node, 'link-target'))}),
	category: (node, cut) => ({kind: 'category', target: cut(childOf(node, 'link-target'))}),
};

const tree = ({text, title}) => {
	const {syntax, source} = parser.parse(text, {pageName: title, retainSyntax: true});
	const place = characters(source), found = [];
	const cut = ({range: [from, until]}) => source.slice(from, until);
	const walk = node => {
		if (Object.hasOwn(ELEMENTS, node.type)) {
			found.push({...ELEMENTS[node.type](node, cut), at: node.range.map(place)});
		}
		node.children.forEach(walk);
	};
	walk(syntax);
	return found;
};

serve(({site}) => {
	({query} = site);
	parser = parserOf(query);
	messages = Object.fromEntries(Object.entries(site.messages ?? {}).map(([name, text]) =>
		[`MediaWiki:${name[0].toUpperCase()}${name.slice(1)}`, text]));
}, async asked => {
	if (asked.want === 'tree') {
		return {tree: tree(asked), back: null, lacks: LACKS};
	}
	if (asked.want === 'html') {
		return {html: await html(asked)};
	}
	const snapshot = await expanded(asked);
	return {text: snapshot.source, lacks: lacking(snapshot)};
}, 'adapter');
