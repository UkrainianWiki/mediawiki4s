"""Static introspection of a MediaWiki client library (Pywikibot) against paraminfo snapshots.

Reads the library's source with `ast` only: nothing of it is imported or run.
Usage: python3 -I pwb_introspect.py {library root} {snapshots dir} {out json}
"""
import ast
import glob
import json
import os
import re
import sys
from collections import defaultdict

LIB, SNAP, OUT = sys.argv[1], sys.argv[2], sys.argv[3]

# ---------------------------------------------------------------- snapshot
modules = {}  # path -> info
for f in sorted(glob.glob(os.path.join(SNAP, '*', 'modules', '*.json'))):
    d = json.load(open(f))
    s = f.split(os.sep)[-3]
    modules[d['path']] = {
        'set': s,
        'name': d['name'],
        'group': d.get('group'),
        'prefix': d.get('prefix', ''),
        'generator': d.get('generator', False),
        'internal': d.get('internal', False),
        'deprecated': d.get('deprecated', False),
        'write': d.get('writerights', False),
        'params': {p['name']: p for p in d['parameters']},
    }

def is_api_module(path):
    m = modules[path]
    return m['group'] != 'format' and not m['internal'] and path not in ('main', 'query')

by_name = defaultdict(set)  # lower name -> paths (doc links)
for p, m in modules.items():
    by_name[m['name'].lower()].add(p)

prefixed = defaultdict(set)  # wire name -> paths
for p, m in modules.items():
    for n in m['params']:
        if m['prefix']:
            prefixed[m['prefix'] + n].add(p)
            if m['generator']:
                prefixed['g' + m['prefix'] + n].add(p)

def query_path(name):
    return 'query+' + name if 'query+' + name in modules else name

# ---------------------------------------------------------------- library
GEN_CTORS = {'PropertyGenerator', 'ListGenerator', 'PageGenerator', 'QueryGenerator',
             'LogEntryListGenerator'}
QUERY_KEYS = {'prop', 'list', 'meta', 'generator'}
API_ROLE = re.compile(r':api:`([^`<#]+)')

fixed_module = {}  # class name -> query path its constructor fixes
classes = {}  # class name -> {'annotated': n, 'properties': n, 'getattr': bool, 'bases': [...]}
functions = []

def unparse(n):
    return None if n is None else ast.unparse(n)

def str_values(node):
    if isinstance(node, ast.IfExp):
        return str_values(node.body) + str_values(node.orelse)
    if isinstance(node, ast.Constant) and isinstance(node.value, str):
        return [v for v in node.value.split('|') if v]
    return []

class Visitor(ast.NodeVisitor):
    def __init__(self, rel):
        self.rel = rel
        self.stack = []

    def visit_ClassDef(self, node):
        info = {'file': self.rel, 'annotated': 0, 'properties': 0, 'getattr': False,
                'bases': [unparse(b) for b in node.bases]}
        for b in node.body:
            if isinstance(b, ast.AnnAssign):
                info['annotated'] += 1
            if isinstance(b, (ast.FunctionDef, ast.AsyncFunctionDef)):
                if b.name in ('__getattr__', '__getitem__'):
                    info['getattr'] = True
                if any(unparse(d) in ('property', 'cached') for d in b.decorator_list):
                    info['properties'] += 1
        classes.setdefault(node.name, info)
        self.stack.append(node.name)
        self.generic_visit(node)
        self.stack.pop()

    def visit_FunctionDef(self, node):
        qual = '.'.join(self.stack + [node.name])
        refs = defaultdict(set)  # path -> signals
        calls = set()
        string_calls = []

        def add(path, signal):
            if path in modules:
                refs[path].add(signal)

        for n in ast.walk(node):
            if isinstance(n, ast.Call):
                fname = n.func.attr if isinstance(n.func, ast.Attribute) else (
                    n.func.id if isinstance(n.func, ast.Name) else None)
                if fname == '__init__' and isinstance(n.func, ast.Attribute) and \
                        isinstance(n.func.value, ast.Call) and n.args and self.stack:
                    for v in str_values(n.args[0]):
                        if query_path(v) in modules:
                            fixed_module[self.stack[-1]] = query_path(v)
                if fname:
                    calls.add(fname)
                    sargs = {i: str_values(a) for i, a in enumerate(n.args) if str_values(a)}
                    skw = {k.arg: str_values(k.value) for k in n.keywords
                           if k.arg and str_values(k.value)}
                    if sargs or skw:
                        string_calls.append((fname, sargs, skw))
                if fname == '_generator' and len(n.args) >= 2:
                    for v in str_values(n.args[1]):
                        add(query_path(v), 'type_arg')
                if fname in GEN_CTORS and n.args:
                    for v in str_values(n.args[0]):
                        add(query_path(v), 'generator-class')
                for kw in n.keywords:
                    if kw.arg == 'action':
                        for v in str_values(kw.value):
                            add(v, 'action')
                    elif kw.arg == 'type_arg':
                        for v in str_values(kw.value):
                            add(query_path(v), 'type_arg')
                    elif kw.arg in QUERY_KEYS:
                        for v in str_values(kw.value):
                            add(query_path(v), 'query-key')
                    elif kw.arg and kw.arg in prefixed:
                        for p in prefixed[kw.arg]:
                            add(p, 'param')
            elif isinstance(n, ast.Attribute) and isinstance(n.ctx, ast.Load):
                calls.add(n.attr)
            elif isinstance(n, ast.Dict):
                for k, v in zip(n.keys, n.values):
                    if isinstance(k, ast.Constant) and isinstance(k.value, str):
                        if k.value == 'action':
                            for x in str_values(v):
                                add(x, 'action')
                        elif k.value == 'type_arg':
                            for x in str_values(v):
                                add(query_path(x), 'type_arg')
                        elif k.value in QUERY_KEYS:
                            for x in str_values(v):
                                add(query_path(x), 'query-key')
                        elif k.value in prefixed:
                            for p in prefixed[k.value]:
                                add(p, 'param')
            elif isinstance(n, ast.Assign):
                for t in n.targets:
                    tname = t.attr if isinstance(t, ast.Attribute) else (
                        t.id if isinstance(t, ast.Name) else None)
                    if tname == 'action':
                        for x in str_values(n.value):
                            add(x, 'action')
                    if isinstance(t, ast.Subscript) and isinstance(t.slice, ast.Constant) \
                            and isinstance(t.slice.value, str):
                        key = t.slice.value
                        if key in QUERY_KEYS:
                            for x in str_values(n.value):
                                add(query_path(x), 'query-key')
                        elif key == 'action':
                            for x in str_values(n.value):
                                add(x, 'action')
                        elif key in prefixed:
                            for p in prefixed[key]:
                                add(p, 'param')
        doc = ast.get_docstring(node) or ''
        for m in API_ROLE.finditer(doc):
            name = m.group(1).strip().lower().replace(' ', '')
            for p in by_name.get(name, ()):
                add(p, 'doc')

        a = node.args
        params = []
        for arg in a.posonlyargs + a.args + a.kwonlyargs:
            if arg.arg in ('self', 'cls'):
                continue
            params.append({'name': arg.arg, 'annotation': unparse(arg.annotation)})
        literals = []
        for arg in a.posonlyargs + a.args + a.kwonlyargs:
            if arg.annotation is not None:
                for sub in ast.walk(arg.annotation):
                    if isinstance(sub, ast.Subscript) and unparse(sub.value) in (
                            'Literal', 'typing.Literal'):
                        vals = [c.value for c in ast.walk(sub.slice)
                                if isinstance(c, ast.Constant) and isinstance(c.value, str)]
                        malformed = any(isinstance(c, ast.BinOp) for c in ast.walk(sub.slice))
                        literals.append({'param': arg.arg, 'values': vals,
                                         'malformed': malformed, 'line': sub.lineno})
        functions.append({
            'file': self.rel, 'line': node.lineno, 'qual': qual, 'name': node.name,
            'public': not node.name.startswith('_') and not any(
                s.startswith('_') for s in self.stack),
            'refs': {p: sorted(s) for p, s in refs.items()},
            'params': params,
            'varargs': a.vararg is not None, 'kwargs': a.kwarg is not None,
            'kwargs_annotation': unparse(a.kwarg.annotation) if a.kwarg else None,
            'returns': unparse(node.returns),
            'literals': literals,
            'calls': sorted(calls),
            'string_calls': string_calls,
            'cls': self.stack[-1] if self.stack else None,
        })
        self.stack.append(node.name)
        self.generic_visit(node)
        self.stack.pop()

    visit_AsyncFunctionDef = visit_FunctionDef

for f in sorted(glob.glob(os.path.join(LIB, '**', '*.py'), recursive=True)):
    rel = os.path.relpath(f, LIB)
    try:
        tree = ast.parse(open(f, encoding='utf-8').read(), filename=rel)
    except SyntaxError as e:
        print('skip', rel, e, file=sys.stderr)
        continue
    Visitor(rel).visit(tree)

STRONG = {'action', 'type_arg', 'generator-class', 'query-key', 'via-helper'}
for fn in functions:
    for c in fn['calls']:
        if c in fixed_module:
            fn['refs'].setdefault(fixed_module[c], [])
            if 'generator-class' not in fn['refs'][fixed_module[c]]:
                fn['refs'][fixed_module[c]].append('generator-class')
by_key = defaultdict(list)
for fn in functions:
    by_key[(fn['file'], fn['name'])].append(fn)
# string arguments bound to a callee's `action` or `type_arg` parameter (same file)
for fn in functions:
    for fname, sargs, skw in fn['string_calls']:
        for callee in by_key.get((fn['file'], fname), []):
            names = [q['name'] for q in callee['params']]
            for role in ('action', 'type_arg'):
                vals = skw.get(role, [])
                if role in names and names.index(role) in sargs:
                    vals = vals + sargs[names.index(role)]
                for v in vals:
                    path = v if role == 'action' else query_path(v)
                    if path in modules:
                        cur = fn['refs'].setdefault(path, [])
                        if role not in cur:
                            cur.append(role)
changed = True
while changed:
    changed = False
    for fn in functions:
        for c in fn['calls']:
            if not c.startswith('_') or c.startswith('__'):
                continue
            for callee in by_key.get((fn['file'], c), []):
                for p, sig in callee['refs'].items():
                    if set(sig) & STRONG:
                        cur = fn['refs'].setdefault(p, [])
                        if 'via-helper' not in cur:
                            cur.append('via-helper'); changed = True
print('fixed-module classes:', fixed_module, file=sys.stderr)
json.dump({'modules': {p: {k: v for k, v in m.items() if k != 'params'} | {
               'api': is_api_module(p)} for p, m in modules.items()},
           'enums': {p: {n: q['type'] for n, q in m['params'].items()
                         if isinstance(q['type'], list)} for p, m in modules.items()},
           'classes': classes, 'functions': functions},
          open(OUT, 'w'), indent=1)
print(len(functions), 'functions,', len(classes), 'classes,', len(modules), 'modules')
