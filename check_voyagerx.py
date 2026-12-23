"""VoyagerX 静态自检：括号配平 / 跨类引用 / 方法存在性（不依赖 JDK）"""
import os, re, sys

ROOT = r"C:\Users\f\WorkBuddy\2026-10-22-22-20-05\VoyagerX"
SRC = os.path.join(ROOT, "app", "src", "main", "java")
PKG = "com.buddy.voyagerx"

files = []
for dp, _, fns in os.walk(SRC):
    for fn in fns:
        if fn.endswith(".java"):
            files.append(os.path.join(dp, fn))

# 收集每个文件：包名、类名、定义的方法名
info = {}
for f in files:
    txt = open(f, encoding="utf-8").read()
    m = re.search(r"package\s+([\w\.]+);", txt)
    pkg = m.group(1) if m else ""
    cls = os.path.splitext(os.path.basename(f))[0]
    methods = set(re.findall(r"\b(?:public|private|protected|static|final|synchronized|\s)*[\w<>\[\],\.\?]+\s+(\w+)\s*\(", txt))
    methods |= set(re.findall(r"(\w+)\s*\([^)]*\)\s*\{", txt))
    info[cls] = {"pkg": pkg, "methods": methods, "text": txt, "path": f}

problems = []

# 1) 括号/引号配平（剔除字符串与注释）
for cls, d in info.items():
    t = d["text"]
    t2 = re.sub(r'"(\\.|[^"\\])*"', '""', t)
    t2 = re.sub(r"'(\\.|[^'\\])*'", "''", t2)
    t2 = re.sub(r"/\*.*?\*/", "", t2, flags=re.S)
    t2 = re.sub(r"//[^\n]*", "", t2)
    for open_c, close_c in [("{", "}"), ("(", ")"), ("[", "]")]:
        if t2.count(open_c) != t2.count(close_c):
            problems.append(f"[括号不配平] {cls}: {open_c}{close_c} {t2.count(open_c)} vs {t2.count(close_c)}")
    if t2.count('"') % 2 != 0:
        problems.append(f"[引号不配平] {cls}")

# 2) 同包内引用的类是否可解析
MY = set(info.keys())
for cls, d in info.items():
    body = re.sub(r"^package.*$", "", d["text"], flags=re.M)
    body = re.sub(r"^import.*$", "", body, flags=re.M)
    imported = set()
    for imp in re.findall(r"^import\s+(?:static\s+)?([\w\.]+);", d["text"], flags=re.M):
        imported.add(imp.rsplit(".", 1)[-1])
    for other in sorted(MY):
        if other == cls:
            continue
        # 用了别的类名（带 . 或直接当类型用）
        used = re.search(r"\b" + other + r"\b", body)
        if not used:
            continue
        same_pkg = info[other]["pkg"] == d["pkg"]
        if not same_pkg and other not in imported:
            problems.append(f"[缺 import] {cls} 使用了 {other}（包 {info[other]['pkg']}）")

# 3) 静态调用形式 ClassName.method( 的方法是否存在
for cls, d in info.items():
    for target, meth in set(re.findall(r"\b([A-Z]\w+)\.(\w+)\s*\(", d["text"])):
        if target not in MY or target == cls:
            continue
        if target == "Models":
            continue  # 内部类构造，不是静态方法
        if meth not in info[target]["methods"]:
            problems.append(f"[方法不存在] {cls} 调用 {target}.{meth}()")

# 4) 内部类引用 Models.Msg 等
if "Models" in info:
    for cls, d in info.items():
        for nested in set(re.findall(r"Models\.(\w+)", d["text"])):
            if nested not in info["Models"]["text"]:
                problems.append(f"[内部类缺失] {cls} 引用 Models.{nested}")

print(f"扫描 {len(files)} 个 java 文件")
if problems:
    print("\n".join(sorted(set(problems))))
    sys.exit(1)
print("静态自检通过：无括号/引号问题、跨类引用完整、静态方法调用均存在")
