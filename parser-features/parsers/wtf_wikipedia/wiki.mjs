// What the adapter and the program for wtf_wikipedia share: the wiki's names as the parser takes
// them, and lines of JSON (see ../README.md).
import {createInterface} from 'node:readline';
import wtf from './wtf/src/index.ts';

const NAMESPACE = {file: 6, category: 14};

/** Adds the wiki's names of files, categories and redirects and its other wikis to those that the
 * parser has built in. */
export const tell = ({namespaces, namespacealiases, magicwords, interwikimap}) => {
	const namesOf = id => [namespaces[id].name, namespaces[id].canonical,
		...namespacealiases.filter(one => one.id === id).map(({alias}) => alias)]
		.filter(Boolean).map(name => name.toLowerCase());
	const redirects = magicwords.find(({name}) => name === 'redirect').aliases
		.map(alias => alias.replace(/^#/u, '').toLowerCase());
	wtf.extend((models, templates, infoboxes, languages, world) => {
		world.i18n.images.push(...namesOf(NAMESPACE.file));
		world.i18n.categories.push(...namesOf(NAMESPACE.category));
		world.i18n.redirects.push(...redirects);
		for (const {prefix, url, language} of interwikimap) {
			if (language === undefined) {
				world.meta.interwiki[prefix] = url.replace(/^(https?:)?\/\//u, '');
			}
		}
	});
};

/** Adds plugins of the parser's authors. */
export const plug = (...plugins) => plugins.forEach(plugin => wtf.extend(plugin));

/** The parser's document of a page. */
export const read = ({text, title}, options = {}) => wtf(text, {title, ...options});

/** The parser has no such call in the page, which is its answer and no fault of ours. */
export class NotFound extends Error {}

/** Whether our code threw, and not the parser. */
const isOurs = error => {
	const [first] = String(error.stack).split('\n').filter(line => /^\s+at .*\//u.test(line));
	return !(error instanceof NotFound) && Boolean(first) && !first.includes('/parser/wtf/');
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
			say({ready: `${wtf.version}-9fc6662`});
			continue;
		}
		try {
			say({id: asked.id, ...answer(asked)});
		} catch (error) {
			console.error(error);
			say({id: asked.id, failed: `${error.name}: ${String(error.message).slice(0, 200)}`,
				...isOurs(error) && {by: us}});
		}
	}
};
