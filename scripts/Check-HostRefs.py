"""Verify host-owned DEX references against the smali in the APK being built."""
import functools
import re
import sys
from pathlib import Path


CLASS = re.compile(r'^\.class ((?:[\w-]+ )*)(L[^;]+;)$', re.M)
MEMBER = re.compile(r'^\.(method|field) ((?:[\w-]+ )*)([\w$<>]+(?:\([^)]*\)\S+|:[^\s=]+))', re.M)
REF = re.compile(r'(L[\w$/]+;)->([\w$<>]+(?:\([^)]*\)[\[\w$/;]+|:[\[\w$/;]+))')
TYPE_REF = re.compile(r'(?:const-class|check-cast|new-instance|instance-of)\s+[^,]+,(?:\s*\w+,)?\s*\[*(L[\w$/]+;)')
PLATFORM = ('Ljava/', 'Ljavax/', 'Landroid/', 'Lorg/json/', 'Ldalvik/')


def check(module, host):
    dirs = sorted(host.glob('smali*'))
    sources = [p.read_text(encoding='utf-8') for p in module.rglob('*.smali')]
    own = {CLASS.search(s).group(2) for s in sources}
    if not own or not dirs:
        raise ValueError('Missing module or host smali')

    @functools.lru_cache(None)
    def definition(cls):
        for directory in dirs:
            path = directory / (cls[1:-1] + '.smali')
            if path.is_file():
                text = path.read_text(encoding='utf-8')
                declaration = CLASS.search(text)
                if not declaration or declaration.group(2) != cls:
                    raise ValueError(f'Unexpected declaration in {path}')
                members = {name: mods.split() for _, mods, name in MEMBER.findall(text)}
                parents = re.findall(r'^\.(?:super|implements) (L[^;]+;)$', text, re.M)
                return declaration.group(1).split(), members, parents
        return None

    def resolve(cls, sig, seen):
        if cls in seen:
            return None
        seen.add(cls)
        data = definition(cls)
        if not data:
            # An SDK parent cannot vouch for an arbitrary missing host method. Glue should
            # reference inherited SDK APIs through their declared SDK owner when necessary.
            return None
        if sig in data[1]:
            return data[1][sig]
        if not sig.startswith('<init>('):
            for parent in data[2]:
                match = resolve(parent, sig, seen)
                if match is not None:
                    return match
        return None

    errors = set()
    count = 0
    for source in sources:
        for line in source.splitlines():
            line = line.strip()
            if not line or line.startswith(('#', '.line')):
                continue
            op = line.split(None, 1)[0].split('/')[0]
            for owner, sig in REF.findall(line):
                if owner in own or owner.startswith(PLATFORM):
                    continue
                count += 1
                data = definition(owner)
                mods = resolve(owner, sig, set())
                if data is None or mods is None:
                    errors.add(f'unknown {owner}->{sig}')
                    continue
                # The injected glue and the obfuscated host classes share the default package.
                static_access = op == 'invoke-static' or op.startswith(('sget', 'sput'))
                if op.startswith(('invoke-', 'iget', 'iput', 'sget', 'sput')):
                    if ('static' in mods) != static_access or 'private' in mods:
                        errors.add(f'access {op} {owner}->{sig}')
                if op in ('invoke-interface', 'invoke-virtual') and ('interface' in data[0]) != (op == 'invoke-interface'):
                    errors.add(f'invoke kind {op} {owner}->{sig}')
            for cls in TYPE_REF.findall(line):
                if cls in own or cls.startswith(PLATFORM):
                    continue
                count += 1
                if definition(cls) is None:
                    errors.add('unknown ' + cls)
    return count, errors


if __name__ == '__main__':
    count, errors = check(Path(sys.argv[1]), Path(sys.argv[2]))
    print('host references checked:', count)
    for error in sorted(errors):
        print('MISSING:', error)
    sys.exit(bool(errors))
