"""Turn pwb-facts.json into a per-module coverage report (markdown on stdout, summary json)."""
import json
import re
import sys
from collections import Counter, defaultdict

facts = json.load(open(sys.argv[1]))
modules, enums, classes, functions = (facts['modules'], facts['enums'], facts['classes'],
                                      facts['functions'])
STRONG = {'action', 'type_arg', 'generator-class', 'query-key', 'via-helper'}
SCALARS = {'bool', 'int', 'str', 'None', 'float', 'bytes'}
CONTAINERS = {'Iterable', 'Iterator', 'Generator', 'list', 'List', 'tuple', 'Tuple', 'set',
              'Set', 'Sequence', 'typing', 'collections', 'abc', 'Optional', 'Union', 'pywikibot',
              'page', 'api', 'data', 'site', 'Any', 'dict', 'Dict', 'Mapping', 'MutableMapping'}
RAW = {'Any', 'dict', 'Dict', 'Mapping', 'MutableMapping', 'object'}

def classify_return(ann):
    if ann is None:
        return 'unannotated', []
    idents = re.findall(r'[A-Za-z_][A-Za-z_0-9]*', ann)
    objs = [i for i in idents if i in classes and i not in CONTAINERS]
    if objs:
        return 'object', sorted(set(objs))
    if any(i in RAW for i in idents):
        return 'raw data', []
    if all(i in SCALARS | CONTAINERS for i in idents):
        return 'scalar', []
    return 'other', []

def param_typing(fn):
    ps = fn['params']
    annotated = sum(1 for p in ps if p['annotation'])
    broad = sum(1 for p in ps if p['annotation'] and re.search(r'\bAny\b', p['annotation']))
    return annotated, len(ps), broad

by_module = defaultdict(list)
for fn in functions:
    for p, sig in fn['refs'].items():
        by_module[p].append((fn, set(sig)))

rows = []
for path, m in sorted(modules.items()):
    if not m['api']:
        continue
    refs = by_module.get(path, [])
    strong_pub = [fn for fn, s in refs if s & STRONG and fn['public']]
    strong_any = [fn for fn, s in refs if s & STRONG]
    weak = [fn for fn, s in refs if not s & STRONG]
    if strong_pub:
        level = 'dedicated'
    elif strong_any:
        level = 'internal only'
    elif weak:
        level = 'parameters/doc only'
    else:
        level = 'none'
    returns = Counter()
    objs = set()
    ann = tot = broad = 0
    kwargs_open = False
    for fn in strong_pub:
        kind, o = classify_return(fn['returns'])
        returns[kind] += 1
        objs.update(o)
        a, t, b = param_typing(fn)
        ann += a; tot += t; broad += b
        kwargs_open |= fn['kwargs'] and not fn['kwargs_annotation']
    rows.append({
        'path': path, 'set': m['set'], 'write': m['write'], 'level': level,
        'functions': [f"{fn['file']}:{fn['line']} {fn['qual']}" for fn in strong_pub][:4],
        'internal': [f"{fn['file']}:{fn['line']} {fn['qual']}" for fn in strong_any
                     if not fn['public']][:2],
        'weak': [f"{fn['file']}:{fn['line']} {fn['qual']}" for fn in weak][:2],
        'returns': dict(returns), 'objects': sorted(objs),
        'params_annotated': ann, 'params_total': tot, 'params_any': broad,
        'kwargs_open': kwargs_open,
    })

# Literal annotations checked against the snapshot's enum values of the referenced modules.
literal_checks = []
for fn in functions:
    for lit in fn['literals']:
        cands = []
        for path in fn['refs']:
            for pname, vals in enums.get(path, {}).items():
                overlap = set(lit['values']) & set(vals)
                if overlap:
                    cands.append((len(overlap), path, pname, vals))
        best = max(cands, default=None)
        literal_checks.append({
            'where': f"{fn['file']}:{lit['line']} {fn['qual']}({lit['param']})",
            'values': lit['values'], 'malformed': lit['malformed'],
            'matched': None if not best else f"{best[1]} {best[2]}",
            'unknown': [] if not best else sorted(set(lit['values']) - set(best[3])),
            'not offered': [] if not best else sorted(set(best[3]) - set(lit['values'])),
        })

def class_depth(name):
    c = classes[name]
    return (f"{name}: {c['annotated']} annotated attrs, {c['properties']} properties"
            + (', dynamic __getattr__/__getitem__' if c['getattr'] else '')
            + (f", bases {', '.join(c['bases'])}" if c['bases'] else ''))

json.dump({'rows': rows, 'literals': literal_checks}, open(sys.argv[2], 'w'), indent=1)

# ---------------------------------------------------------------- markdown
out = []
w = out.append
w('# Pywikibot 11.10.0 against the mediawiki4s snapshots (static introspection)\n')
for s in ('core', 'wikibase', 'wikimedia'):
    rs = [r for r in rows if r['set'] == s]
    c = Counter(r['level'] for r in rs)
    w(f"- **{s}**: {len(rs)} modules: " + ', '.join(
        f"{k} {c[k]}" for k in ('dedicated', 'internal only', 'parameters/doc only', 'none')))
w('')
ded = [r for r in rows if r['level'] == 'dedicated']
ret = Counter()
for r in ded:
    ret.update(r['returns'])
a = sum(r['params_annotated'] for r in ded); t = sum(r['params_total'] for r in ded)
w(f"Dedicated public functions' returns: {dict(ret)}")
w(f"Their parameters: {a}/{t} annotated, {sum(r['params_any'] for r in ded)} with Any; "
  f"open **kwargs in {sum(r['kwargs_open'] for r in ded)} modules\n")
objs = Counter(o for r in ded for o in r['objects'])
w('Object classes returned (by modules):')
for o, n in objs.most_common(15):
    w(f"- {n:3} {class_depth(o)}")
w('')
for s in ('core', 'wikibase', 'wikimedia'):
    w(f'## {s}\n')
    w('| Module | W | Level | Params annotated | Returns | Where |')
    w('|---|---|---|---|---|---|')
    for r in [r for r in rows if r['set'] == s]:
        where = (r['functions'] or r['internal'] or r['weak'] or [''])[0]
        rt = ', '.join(f"{k} {v}" for k, v in r['returns'].items())
        if r['objects']:
            rt += ' (' + ', '.join(r['objects'][:3]) + ')'
        pa = f"{r['params_annotated']}/{r['params_total']}" if r['level'] == 'dedicated' else ''
        if r['kwargs_open']:
            pa += ' +**kw'
        w(f"| `{r['path']}` | {'w' if r['write'] else ''} | {r['level']} | {pa} | {rt} | {where} |")
    w('')
w('## Literal annotations against the snapshot\n')
for l in literal_checks:
    if l['matched'] or l['malformed']:
        w(f"- {l['where']}: {l['values']} -> {l['matched']}"
          + (' **malformed (string | string inside Literal)**' if l['malformed'] else '')
          + (f"; unknown to the snapshot: {l['unknown']}" if l['unknown'] else '')
          + (f"; not offered: {l['not offered']}" if l['not offered'] else ''))
print('\n'.join(out))
