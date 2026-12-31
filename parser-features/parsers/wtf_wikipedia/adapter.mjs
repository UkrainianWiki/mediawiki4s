// Asks wtf_wikipedia our cases: a line of JSON in, a line of JSON out (see ../README.md).
import {plug, read, serve, tell} from './wiki.mjs';
import html from './wtf/html/index.js';
import i18n from './wtf/i18n/index.js';

plug(html, i18n);

let options;

serve(({site: {query}}) => {
	tell(query);
	options = {lang: query.general.lang, domain: new URL(query.general.base).host};
}, asked => ({html: read(asked, options).html({title: false})}), 'adapter');
