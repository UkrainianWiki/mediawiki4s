"""For each public Pywikibot function that sends a module: which of its arguments flow into which
wire parameter, directly (`params['apfrom'] = start`, `gapfrom=start`) or through an expression."""
import ast, glob, json, os, sys
from collections import Counter
LIB, FACTS, OUT = sys.argv[1:4]
facts = json.load(open(FACTS))
prefixed = set()
for f in glob.glob(os.path.join(sys.argv[4], '*', 'modules', '*.json')):
    d = json.load(open(f))
    for p in d['parameters']:
        prefixed.add(d['prefix'] + p['name'])
        if d.get('generator'):
            prefixed.add('g' + d['prefix'] + p['name'])
STRONG = {'action', 'type_arg', 'generator-class', 'query-key', 'via-helper'}
targets = {(fn['file'], fn['line']) for fn in facts['functions']
           if fn['public'] and any(set(s) & STRONG for s in fn['refs'].values())}
out = []
for f in glob.glob(os.path.join(LIB, '**', '*.py'), recursive=True):
    rel = os.path.relpath(f, LIB)
    for node in ast.walk(ast.parse(open(f).read())):
        if not isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef)) or (rel, node.lineno) not in targets:
            continue
        args = {a.arg for a in node.args.args + node.args.kwonlyargs + node.args.posonlyargs} - {'self', 'cls'}
        bind = {}
        def note(wire, value):
            names = {n.id for n in ast.walk(value) if isinstance(n, ast.Name)} & args
            for a in names:
                kind = 'direct' if isinstance(value, ast.Name) else 'converted'
                if bind.get(a, (None, None))[1] != 'direct':
                    bind[a] = (wire, kind)
        for n in ast.walk(node):
            if isinstance(n, ast.Call):
                for kw in n.keywords:
                    if kw.arg in prefixed:
                        note(kw.arg, kw.value)
            elif isinstance(n, ast.Dict):
                for k, v in zip(n.keys, n.values):
                    if isinstance(k, ast.Constant) and k.value in prefixed:
                        note(k.value, v)
            elif isinstance(n, ast.Assign):
                for t in n.targets:
                    if isinstance(t, ast.Subscript) and isinstance(t.slice, ast.Constant) and t.slice.value in prefixed:
                        note(t.slice.value, n.value)
        out.append({'fn': f'{rel}:{node.lineno} {node.name}', 'args': sorted(args),
                    'bound': {a: list(v) for a, v in bind.items()}})
json.dump(out, open(OUT, 'w'), indent=1)
c = Counter()
for r in out:
    for a in r['args']:
        c[r['bound'][a][1] if a in r['bound'] else 'not traced'] += 1
print(len(out), 'functions;', dict(c))
for r in out:
    if r['fn'].endswith((' allpages', ' categorymembers', ' recentchanges', ' search')):
        print(r['fn'], json.dumps(r['bound']), 'untraced:', [a for a in r['args'] if a not in r['bound']])
