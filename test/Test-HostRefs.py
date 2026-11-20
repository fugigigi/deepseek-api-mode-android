"""Cover false positives in the gate that runs before packaging the APK."""
import importlib.util
import sys
import tempfile
from pathlib import Path

spec = importlib.util.spec_from_file_location('hostrefs', Path(__file__).resolve().parents[1] / 'scripts' / 'Check-HostRefs.py')
checker = importlib.util.module_from_spec(spec)
spec.loader.exec_module(checker)
with tempfile.TemporaryDirectory(dir=sys.argv[1] if len(sys.argv) > 1 else None) as temp:
    root = Path(temp)
    (root / 'smali').mkdir()
    module = root / 'module'
    module.mkdir()
    (root / 'smali' / 'Host.smali').write_text('.class public LHost;\n.super LBase;\n')
    (root / 'smali' / 'Base.smali').write_text('.class public LBase;\n.super Ljava/lang/Object;\n.method public real()V\n.field public static count:I\n.method public constructor <init>(I)V\n')
    glue = module / 'Glue.smali'
    glue.write_text('.class public LGlue;\n.super Ljava/lang/Object;\n'
                    'invoke-virtual {v0}, LHost;->real()V\nsget v0, LHost;->count:I\n')
    assert checker.check(module, root) == (2, set())
    with glue.open('a') as f:
        f.write('invoke-virtual {v0}, LHost;->missing()V\ninvoke-direct {v0, v1}, LHost;-><init>(I)V\n'
                'invoke-static {}, LHost;->real()V\niget v1, v0, LHost;->count:I\n'
                'instance-of v0, v1, LNeverDefined;\n')
    count, errors = checker.check(module, root)
    assert count == 7 and len(errors) == 5, (count, errors)
print('PASS: inherited references, missing host members, constructors, invoke/access kinds and cast targets')
