// Asks wikitext2html our cases: a line of JSON in, a line of JSON out (see ../README.md).
import {readFileSync} from 'node:fs';
import {createInterface} from 'node:readline';
import {fileURLToPath} from 'node:url';
import {wikitextToHtml} from 'wikitext2html';

const {version} = JSON.parse(readFileSync(
	new URL('./node_modules/wikitext2html/package.json', import.meta.url), 'utf8'));

const say = value => process.stdout.write(`${JSON.stringify(value)}\n`);

// Whether this adapter threw, and not the parser: the first code of a file that is not Node's own.
const isOurs = error => {
	const [first] = String(error.stack).split('\n').filter(line => /^\s+at .*\//u.test(line));
	return Boolean(first?.includes(fileURLToPath(import.meta.url)));
};

/** The one thing that the parser can be told: where a link to a page leads. */
let options;
for await (const line of createInterface({input: process.stdin, crlfDelay: Infinity})) {
	const {site, id, text, want} = JSON.parse(line);
	if (site) {
		options = {linkURLTemplate: site.query.general.articlepath.replace('$1', '$PAGE')};
		say({ready: version});
		continue;
	}
	try {
		say(want === 'html' ? {id, html: wikitextToHtml(text, options)} : {id, failed: `no ${want}`});
	} catch (error) {
		say({
			id, failed: error.name, told: [String(error.message).slice(0, 200)],
			...isOurs(error) && {by: 'adapter'},
		});
	}
}
