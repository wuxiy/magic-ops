#!/usr/bin/env python3
"""变更留痕闸门。有问题时退出码 1。

把开发流程文档里靠人记住的规则改成按变更文件路径判定:
  1. 命中计划触发条件的变更，同一批变更里必须有 docs/plans/ 下的文件。
  2. 改了源码或测试，同一批变更里必须有 docs/logs/ 下的日记。
  3. 新增的带日期文档和日记必须符合命名规则（存量文件不追溯）。

用法:
  python3 scripts/check_change_trace.py --base <ref> [--head <ref>]   比较两个提交之间的变更
  python3 scripts/check_change_trace.py --self-test                    跑内置用例
不传 --head 时与工作树比较（包含未跟踪文件，不改动索引），用于提交前自查。
"""
import argparse
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SKIP_PREFIX = ('magic-api-source/',)

# 每条触发条件对应一批路径。只看主代码和配置；只改测试不触发计划。
TRIGGERS = [
    ('API 契约', [r'/src/main/java/.*/(api|controller|dto|web)/', r'/src/main/java/.*Controller\.java$']),
    ('数据库/模型形态', [r'/db/migration/', r'/src/main/java/.*/entity/']),
    ('认证或权限', [r'/src/main/java/.*/security/', r'/src/main/java/.*/sso/', r'/src/main/java/.*/init/DataInitializer\.java$',
                r'/src/main/java/.*/(init/)?ProdRequiredSecrets\.java$']),
    ('审批、签名、发布', [r'^magicops-sign/src/main/', r'/src/main/java/.*/publish/', r'/src/main/java/.*/packageMgmt/']),
    ('外部集成', [r'^magicops-http/src/main/', r'/src/main/java/.*/adapter/', r'/src/main/java/.*/datasource/']),
    ('数据修复或 SQL Guard', [r'^magicops-sql-guard/src/main/', r'/src/main/java/.*/repair/', r'/src/main/java/.*/query/']),
    ('审计可靠性或脱敏', [r'^magicops-audit/src/main/', r'/src/main/java/.*/audit/', r'/src/main/java/.*/pipeline/']),
    ('密钥管理与加解密', [r'^magicops-crypto/src/main/', r'/src/main/java/.*/(KeyRotation|KeyManagement|key/)']),
    ('Arthas 诊断命令', [r'^magicops-diagnosis/src/main/']),
    ('部署与环境行为', [r'^docker-compose\.yml$', r'^docker/', r'^deploy/', r'/src/main/resources/application[^/]*\.yml$', r'Dockerfile']),
]
SOURCE = re.compile(r'/src/(main|test)/')
DATED_NAME = re.compile(r'^\d{4}-\d{2}-\d{2}-\d{4}-[a-z0-9-]+\.md$')
DATED_DIRS = ('plans', 'requirements', 'discussions', 'input', 'audits', 'analysis')


def git_out(*args):
    """跑一条 git 命令并返回标准输出；引用不存在等错误给出明确提示，而不是抛堆栈。"""
    r = subprocess.run(['git', '-C', ROOT, *args], capture_output=True, text=True)
    if r.returncode != 0:
        raise SystemExit(f'check_change_trace: git {" ".join(args)} 失败：{r.stderr.strip()[:300]}')
    return r.stdout


def changed_files(base, head):
    """返回 [(状态, 路径, 是否模块结构变化)]；head 为 None 时与工作树比较，并把未跟踪文件算作新增。不改动索引。"""
    if head:
        args = ['diff', '--name-status', '-M', f'{base}...{head}']
        diff_args = [f'{base}...{head}']
    else:
        args = ['diff', '--name-status', '-M', base]
        diff_args = [base]
    out = git_out(*args)
    files = []
    for line in out.splitlines():
        cols = line.split('\t')
        files.append((cols[0], cols[-1]))
    if not head:
        untracked = subprocess.run(['git', '-C', ROOT, 'ls-files', '--others', '--exclude-standard'],
                                   capture_output=True, check=True, text=True).stdout.splitlines()
        files.extend(('A', u) for u in untracked)
    result = []
    for status, path in files:
        if path.startswith(SKIP_PREFIX):
            continue
        # 模块依赖或模块清单变化才算多模块架构变化；只升第三方依赖版本不算
        module_change = False
        if path.endswith('pom.xml') and status != 'D':
            diff = git_out('diff', '-U0', *diff_args, '--', path)
            added = [l for l in diff.splitlines() if l.startswith('+') and not l.startswith('+++')]
            module_change = any(re.search(r'<module>|<artifactId>magicops-', l) for l in added)
        result.append((status, path, module_change))
    return result


def evaluate(files):
    """返回 (问题列表, 触发的条件列表)。"""
    problems, hits = [], []
    paths = [p for _, p, _ in files]
    for name, patterns in TRIGGERS:
        if any(re.search(pat, p) for p in paths for pat in patterns):
            hits.append(name)
    if any(module for _, _, module in files):
        hits.append('多模块架构')
    if hits and not any(p.startswith('docs/plans/') for p in paths):
        problems.append(f'命中计划触发条件 {hits}，但这批变更没有修改 docs/plans/ 下的计划')
    if any(SOURCE.search(p) for p in paths) and not any(p.startswith('docs/logs/') for p in paths):
        problems.append('修改了源码或测试，但这批变更没有修改 docs/logs/ 下的日记')
    for status, p, _ in files:
        if status not in ('A', 'R'):
            continue
        parts = p.split('/')
        if len(parts) == 3 and parts[0] == 'docs' and parts[1] in DATED_DIRS and parts[2] != 'README.md' and not DATED_NAME.match(parts[2]):
            problems.append(f'新增文档 {p} 的文件名应为 YYYY-MM-DD-HHMM-topic.md')
        if p.startswith('docs/logs/') and not re.match(r'^docs/logs/\d{4}/\d{2}-\d{2}\.md$', p):
            problems.append(f'新增日记 {p} 的路径应为 docs/logs/<year>/<month-day>.md')
    return problems, hits


def self_test():
    cases = [
        ('只改文档', [('M', 'docs/design/app-overview.md', False)], []),
        ('Console 新增端点且没有计划', [('M', 'magicops-console/src/main/java/top/cywu/magicops/console/api/ScriptController.java', False),
                                   ('A', 'docs/logs/2026/12-05.md', False)], ['计划触发条件']),
        ('Console 新增端点且有计划', [('M', 'magicops-console/src/main/java/top/cywu/magicops/console/api/ScriptController.java', False),
                                   ('A', 'docs/logs/2026/12-05.md', False), ('A', 'docs/plans/2026-12-06-0000-x.md', False)], []),
        ('改测试没写日记', [('M', 'magicops-sign/src/test/java/top/cywu/magicops/sign/KeyProviderTest.java', False)], ['日记']),
        ('改配置', [('M', 'magicops-runtime/src/main/resources/application-prod.yml', False)], ['计划触发条件', '日记']),
        ('只升第三方依赖', [('M', 'magicops-console/pom.xml', False), ('A', 'docs/logs/2026/12-06.md', False)], []),
        ('新增模块依赖', [('M', 'magicops-runtime/pom.xml', True), ('A', 'docs/logs/2026/12-06.md', False)], ['计划触发条件']),
        ('新增文档命名不合规', [('A', 'docs/plans/2026-12-06-x.md', False)], ['YYYY-MM-DD-HHMM']),
    ]
    failed = 0
    for name, files, expected in cases:
        problems, _ = evaluate(files)
        ok = len(problems) == len(expected) and all(any(e in prob for prob in problems) for e in expected)
        print(f"{'ok  ' if ok else 'FAIL'} {name}: {problems}")
        failed += 0 if ok else 1
    return 1 if failed else 0


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--base')
    ap.add_argument('--head')
    ap.add_argument('--self-test', action='store_true')
    a = ap.parse_args()
    if a.self_test:
        return self_test()
    if not a.base:
        print('用法: check_change_trace.py --base <ref> [--head <ref>]')
        return 2
    files = changed_files(a.base, a.head)
    if not files:
        print('check_change_trace: 没有变更')
        return 0
    problems, hits = evaluate(files)
    if hits:
        print(f'命中计划触发条件: {hits}')
    if problems:
        for p in problems:
            print('check_change_trace: ' + p)
        return 1
    print(f'check_change_trace: 通过（{len(files)} 个文件）')
    return 0


if __name__ == '__main__':
    sys.exit(main())
