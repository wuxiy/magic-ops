#!/usr/bin/env python3
"""仓库约定检查：文档引用、测试示例、backlog 表、Java 包布局。用法: python3 scripts/check_repo.py   有问题时退出码 1。

检查项（每项对应一条原先写在文档里、靠人工执行的规则）:
  1. Markdown 里引用的仓库路径和相对链接必须存在。历史记录（logs、plans、audits、analysis、discussions、input）写的是当时的情况，不检查；需求文档是长期有效的 owner doc，照常检查。
  2. 代码、配置和脚本注释里引用的 docs/ 路径必须存在。
  3. 文档里给出的 `-Dtest=类#方法` 示例必须对应真实存在的测试类和方法。
  4. `docs/backlog/README.md` 工作项表格的列数、状态和自主性取值合法，引用的路径存在。
  5. `magicops-*` 模块的 Java 源码位于 `top/cywu/magicops/` 包下，不保留占位包名。
  6. `docker-compose.yml` 不给 runtime 服务传递签名私钥：ADR 0001 规定 Runtime 只持有公钥验签材料。
文件命名规则只对新增文件强制，见 `scripts/check_change_trace.py`。

只依赖标准库。`magic-api-source/` 是上游快照，不检查。
"""
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SKIP_PREFIX = ('magic-api-source/',)

ROOT_FILES = {'AGENTS.md', 'CLAUDE.md', 'README.md', 'DESIGN.md', 'PRODUCT.md', 'LICENSE', 'Makefile', 'pom.xml',
              'docker-compose.yml', '.gitleaks.toml', '.gitignore', '.env.example', '.github/workflows/ci.yml',
              'magicops-architecture.md', 'magicops-project-doc.md'}
CODE_SUFFIXES = ('.java', '.yml', '.yaml', '.xml', '.sh', '.ts', '.vue', '.properties', '.json', '.toml')
STATUSES = {'idea', 'needs-requirement', 'needs-design', 'needs-plan', 'needs-implementation', 'ready',
            'in-progress', 'blocked', 'done'}
AUTONOMY = {'implement', 'plan-first', 'ask-first', 'research-only', 'blocked'}

problems = []


def modules():
    """根 pom 里声明的模块目录名。"""
    with open(os.path.join(ROOT, 'pom.xml'), encoding='utf-8') as f:
        return set(re.findall(r'<module>([^<]+)</module>', f.read()))


MODULES = modules()


def is_path_like(span):
    if span.startswith(('docs/', '.github/', 'scripts/', 'deploy/', 'docker/')):
        return True
    if span in ROOT_FILES or span.split('/')[0] in ROOT_FILES:
        return True
    return '/' in span and span.split('/')[0] in MODULES


def tracked(suffixes):
    out = subprocess.run(['git', '-C', ROOT, 'ls-files', '-z'], capture_output=True, check=True).stdout.decode('utf-8')
    for name in out.split('\0'):
        # 已删除但还没暂存的文件仍在索引里：工作树里没有内容可查，跳过
        if name and not name.startswith(SKIP_PREFIX) and name.endswith(suffixes) and os.path.lexists(os.path.join(ROOT, name)):
            yield name


def exists(path):
    return os.path.lexists(os.path.join(ROOT, path))


def add(kind, where, detail):
    problems.append(f'{kind}: {where}: {detail}')


def strip_placeholders(token):
    """去掉行号、锚点和结尾标点；含占位符或通配符的路径不检查。"""
    token = token.strip().rstrip('.,;:)，。；：）')
    token = re.sub(r'#\S*$', '', token)
    token = re.sub(r':\d+(-\d+)?$', '', token)
    if any(c in token for c in '<>*?…$={}| \\') or not token:
        return None
    return token


def check_path(token, where, base_dir, kind):
    token = strip_placeholders(token)
    if token is None:
        return
    candidates = [token, os.path.normpath(os.path.join(base_dir, token))]
    if any(exists(c) for c in candidates):
        return
    # 被 .gitignore 忽略的路径（构建产物、本地 .env）在干净检出里本来就不存在
    for c in candidates:
        if subprocess.run(['git', '-C', ROOT, 'check-ignore', '-q', c]).returncode == 0:
            return
    add(kind, where, f'引用的路径不存在: {token}')


RECORD_PREFIXES = ('docs/logs/', 'docs/plans/', 'docs/audits/', 'docs/analysis/', 'docs/discussions/', 'docs/input/')


def is_record(name):
    return name.startswith(RECORD_PREFIXES)


def check_markdown():
    for name in tracked(('.md',)):
        if is_record(name):
            continue
        base_dir = os.path.dirname(name)
        with open(os.path.join(ROOT, name), encoding='utf-8') as f:
            text = f.read()
        where = name
        in_code = False
        for line in text.splitlines():
            if line.strip().startswith('```'):
                in_code = not in_code
                continue
            if in_code:
                continue
            for target in re.findall(r'\]\(([^)\s]+)\)', line):
                if re.match(r'^[a-z][a-z0-9+.-]*:', target) or target.startswith('#'):
                    continue
                check_path(target.split('#')[0], where, base_dir, '链接')
            for span in re.findall(r'`([^`\n]+)`', line):
                span = span.split()[0] if span.split() else span
                if is_path_like(span):
                    check_path(span, where, base_dir, '路径')


def check_code_refs():
    pattern = re.compile(r'docs/[A-Za-z0-9_./-]+\.(?:md|sh|json|yml)')
    for name in tracked(CODE_SUFFIXES):
        if name.endswith('package-lock.json'):
            continue
        try:
            with open(os.path.join(ROOT, name), encoding='utf-8') as f:
                text = f.read()
        except (UnicodeDecodeError, IsADirectoryError):
            continue
        for ref in set(pattern.findall(text)):
            if not exists(ref):
                add('代码引用', name, f'注释或配置引用的文档不存在: {ref}')


def find_test_class(name):
    for path in tracked(('.java',)):
        if f'/src/test/java/' in path and os.path.basename(path) == name + '.java':
            return path
    return None


def check_test_examples():
    pattern = re.compile(r'-Dtest=([A-Za-z0-9_]+)(?:#([A-Za-z0-9_]+))?')
    for name in tracked(('.md',)):
        if is_record(name):
            continue  # 历史记录里的命令按当时的情况描述，不要求现在仍可运行
        with open(os.path.join(ROOT, name), encoding='utf-8') as f:
            text = f.read()
        for cls, method in set(pattern.findall(text)):
            path = find_test_class(cls)
            if path is None:
                add('测试示例', name, f'-Dtest={cls}: 测试类不存在')
                continue
            if method:
                with open(os.path.join(ROOT, path), encoding='utf-8') as f:
                    if not re.search(r'\bvoid\s+' + re.escape(method) + r'\s*\(', f.read()):
                        add('测试示例', name, f'-Dtest={cls}#{method}: 测试方法不存在于 {path}')


def check_package_layout():
    for name in tracked(('.java',)):
        parts = name.split('/')
        if parts[0].startswith('magicops-') and 'java' in parts:
            i = parts.index('java')
            if parts[i + 1:i + 4] != ['top', 'cywu', 'magicops']:
                add('包名', name, 'Java 源码应位于 src/{main,test}/java/top/cywu/magicops/ 下')


def check_backlog():
    name = 'docs/backlog/README.md'
    if not exists(name):
        return
    header = None
    for i, line in enumerate(open(os.path.join(ROOT, name), encoding='utf-8'), 1):
        if not line.startswith('|'):
            continue
        cells = [c.strip() for c in line.strip().strip('|').split('|')]
        if header is None:
            header = cells
            continue
        if all(set(c) <= set('-: ') for c in cells):
            continue
        if len(cells) != len(header):
            add('backlog', f'{name}:{i}', f'列数 {len(cells)}，表头 {len(header)}')
            continue
        item, status, autonomy = cells[1], cells[5], cells[6]
        if not re.match(r'^(done|in-progress|blocked|idea|needs-[a-z]+|ready)', status):
            add('backlog', f'{name}:{i}', f'“{item[:20]}”的状态取值不合法: {status}')
        if autonomy not in AUTONOMY:
            add('backlog', f'{name}:{i}', f'“{item[:20]}”的自主性取值不合法: {autonomy}')
        for col in (2, 3, 4):
            for ref in re.findall(r'`([^`]+)`', cells[col]):
                check_path(ref, f'{name}:{i}', 'docs/backlog', 'backlog 路径')


def compose_key_distribution(lines):
    """返回 (runtime 服务含私钥变量, console 服务含私钥变量, console 服务含公钥变量)。"""
    services = {}
    current = None
    for line in lines:
        m = re.match(r'^  ([A-Za-z0-9_-]+):\s*$', line)
        if m:
            current = m.group(1)
            services[current] = []
        elif current is not None:
            services[current].append(line)
    # 映射写法 `VAR: value` 与列表写法 `- VAR=value` 都识别
    has = lambda name, var: any(re.match(r'\s*-?\s*' + var + r'\s*[:=]', l) for l in services.get(name, []))
    return has('runtime', 'MAGICOPS_PRIVATE_KEY'), has('console', 'MAGICOPS_PRIVATE_KEY'), \
        has('console', 'MAGICOPS_PUBLIC_KEY')


def check_compose_keys():
    name = 'docker-compose.yml'
    if not exists(name):
        return
    with open(os.path.join(ROOT, name), encoding='utf-8') as f:
        runtime_has_private, console_has_private, console_has_public = compose_key_distribution(f)
    if runtime_has_private:
        add('密钥分配', name, 'runtime 服务不得接收签名私钥 MAGICOPS_PRIVATE_KEY（ADR 0001：Runtime 只持有公钥验签材料）')
    if not console_has_private or not console_has_public:
        add('密钥分配', name, 'console 服务负责签名，需要 MAGICOPS_PRIVATE_KEY 和 MAGICOPS_PUBLIC_KEY')


def main():
    check_markdown()
    check_code_refs()
    check_test_examples()
    check_package_layout()
    check_backlog()
    check_compose_keys()
    if problems:
        for p in problems:
            print(p)
        print(f'check_repo: {len(problems)} 个问题')
        return 1
    print('check_repo: 通过')
    return 0


if __name__ == '__main__':
    sys.exit(main())
