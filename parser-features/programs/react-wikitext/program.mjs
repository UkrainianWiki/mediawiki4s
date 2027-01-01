// The probes of runs.py with react-wikitext: see ../README.md. It has a tree of the syntax, with
// all that a page has as it is written, and one of the meaning, with bold text, lists and tables.
import {toPlainText} from 'react-wikitext/query';
import {NotFound, compiled, parserOf, serve} from './wiki.mjs';

const parser = parserOf();

const childOf = (node, type) => node.children.find(child => child.type === type);

const cutter = ({source}) => ({range: [from, until]}) => source.slice(from, until);

/** The nodes of a tree, each before what stands in it. */
const nodesOf = node => [node, ...(node.children ?? []).flatMap(nodesOf)];

const read = ({text, call, name}) => {
	const snapshot = parser.parse(text, {retainSyntax: true}), cut = cutter(snapshot);
	const found = nodesOf(snapshot.syntax).find(({type, props}) =>
		type === 'template' && props.name === `Template:${call}`);
	if (!found) {
		throw new NotFound('the parser found no such call');
	}
	const value = found.children.findLast(({type, props}) =>
		type === 'parameter' && props.name === name);
	return value ? cut(childOf(value, 'parameter-value')) : null;
};

const SYNTAX = {
	template: (node, cut) => ['template', cut(childOf(node, 'template-name')).trim()],
	arg: (node, cut) => ['parameter', cut(childOf(node, 'arg-name')).trim()],
	ext: node => ['tag', node.props.name],
	comment: () => ['comment', null],
	heading: node => ['heading', String(node.props.level)],
	link: (node, cut) => ['link', cut(childOf(node, 'link-target'))],
	table: () => ['table', null],
};

const MEANING = {
	template: node => ['template', node.displayName],
	argument: node => ['parameter', node.name],
	extension: node => ['tag', node.name],
	reference: () => ['tag', 'ref'],
	comment: () => ['comment', null],
	heading: node => ['heading', String(node.level)],
	link: node => ['link', node.target],
	table: () => ['table', null],
	strong: () => ['bold', null],
};

/** Bold text is an element in the tree of the meaning only. */
const tree = ({text, kinds}) => {
	const snapshot = parser.parse(text, {retainSyntax: true}), cut = cutter(snapshot);
	const [names, root] = kinds.includes('bold')
		? [MEANING, snapshot.ast] : [SYNTAX, snapshot.syntax];
	const walk = node => {
		const inside = (node.children ?? []).flatMap(walk);
		if (!Object.hasOwn(names, node.type)) {
			return inside;
		}
		const [kind, name] = names[node.type](node, cut);
		return [{kind, name, children: inside}];
	};
	return walk(root);
};

const isHtml = (node, ...tags) => node.type === 'htmlElement' && tags.includes(node.tag);
const isTable = node => node.type === 'table' || isHtml(node, 'table');
const isList = node => ['list', 'definitionList'].includes(node.type) || isHtml(node, 'ul', 'ol');

/** The words of a node without what `leaves` leaves out of it. */
const words = (node, leaves) => nodesOf(node).slice(1).some(leaves)
	? node.children.filter(child => !leaves(child)).map(child => words(child, leaves)).join(' ')
	: toPlainText(node);

/** The nodes that `are` right, without those in another table or list, as `stops` tells. */
const within = (node, are, stops) => (node.children ?? []).flatMap(child =>
	are(child) ? [child] : stops(child) ? [] : within(child, are, stops));

const isRow = node => node.type === 'tableRow' || isHtml(node, 'tr');
const isCell = node => node.type === 'tableCell' || isHtml(node, 'td', 'th');

const tables = async asked => nodesOf((await expanded(asked)).ast).filter(isTable).map(table =>
	within(table, isRow, isTable).map(row =>
		within(row, isCell, isTable).map(cell => words(cell, isTable))));

const ITEMS = {definitionTerm: 'dt', definitionDescription: 'dd'};

const lists = async asked => {
	const found = [];
	const walk = (node, level, marks) => {
		const inside = isList(node) ? level + 1 : level;
		const own = node.type === 'list' ? (node.ordered ? 'ol' : 'ul')
			: isHtml(node, 'ul', 'ol') ? node.tag : marks;
		if (node.type === 'listItem' || isHtml(node, 'li') || Object.hasOwn(ITEMS, node.type)) {
			found.push([ITEMS[node.type] ?? own, level, words(node, isList)]);
		}
		for (const child of node.children ?? []) {
			walk(child, inside, own);
		}
	};
	walk((await expanded(asked)).ast, 0, 'ul');
	return found;
};

/** The page with its templates put in, under the names that the parser's own settings know. */
const expanded = asked => compiled(parser, {...asked, pages: Object.fromEntries(
	Object.entries(asked.pages).map(([title, text]) =>
		[`Template:${title.slice(title.indexOf(':') + 1)}`, text]))});

const weblinks = async asked => nodesOf((await expanded(asked)).ast)
	.filter(node => node.type === 'link' && ['external', 'bareExternal'].includes(node.kind))
	.map(node => [node.target,
		node.kind === 'external' && node.children.length > 0 ? toPlainText(node) : null]);

const tags = async asked => nodesOf((await expanded(asked)).ast)
	.filter(node => node.type === 'htmlElement')
	.map(node => [node.tag,
		Object.fromEntries(node.attributes.map(({name, value}) => [name, value]))]);

const EMPHASIS = {strong: 'bold', emphasis: 'italic'};

const emphasis = async asked => nodesOf((await expanded(asked)).ast)
	.filter(({type}) => Object.hasOwn(EMPHASIS, type))
	.map(node => [EMPHASIS[node.type], toPlainText(node)]);

const ROWS = {read: ['value', read], tree: ['tree', tree],
	tables: ['tables', tables], lists: ['lists', lists],
	weblinks: ['weblinks', weblinks], tags: ['tags', tags], emphasis: ['emphasis', emphasis]};

serve(() => {}, async asked => {
	if (!Object.hasOwn(ROWS, asked.row)) {
		return {cannot: asked.row};
	}
	const [key, answer] = ROWS[asked.row];
	return {[key]: await answer(asked)};
}, 'program');
