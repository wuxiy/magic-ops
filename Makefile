# MagicOps 常用命令。直接运行 `make` 列出全部目标。
# 命令只在这里维护一份：文档不再复制命令表，需要时指向本文件。

MVN ?= mvn
FRONTENDS := magicops-console/frontend magicops-console/frontend-diagnosis

.DEFAULT_GOAL := help
.PHONY: help install package test test-module frontend-build e2e e2e-docker \
         run-console run-runtime lint check-trace

help: ## 列出全部命令
	@awk 'BEGIN { FS = ":.*##" } /^[a-zA-Z_-]+:.*##/ { printf "  \033[36m%-16s\033[0m %s\n", $$1, $$2 }' $(MAKEFILE_LIST)

install: ## 全部模块安装到本地仓库（跳过测试）
	$(MVN) install -DskipTests

package: ## 全部模块打包（跳过测试），产物在各模块 target/ 下
	$(MVN) package -DskipTests

test: ## 全量单元/集成测试（先 clean，结尾打印权威测试汇总；有失败则非零退出）
	$(MVN) clean test
	python3 scripts/test_summary.py

test-module: ## 单模块测试：make test-module MODULE=magicops-sign [TEST=类#方法]（自动先构建上游模块）
	@test -n "$(MODULE)" || { echo "用法: make test-module MODULE=<模块目录名> [TEST=类#方法]"; exit 2; }
	$(MVN) -q -pl $(MODULE) -am install -DskipTests
	$(MVN) clean test -pl $(MODULE) $(if $(TEST),-Dtest=$(TEST))
	python3 scripts/test_summary.py . $(MODULE)

frontend-build: ## 两个前端类型检查并构建，产物写入 Console 的 static/
	@for d in $(FRONTENDS); do ( cd $$d && npm ci && npm run build ) || exit 1; done

e2e: package ## H2 闭环 E2E（需要 8080、8081 端口空闲）
	bash docs/testing/e2e/e2e-closed-loop-test.sh

e2e-docker: package ## Docker + PostgreSQL 闭环 E2E：会覆盖本地 .env 且不恢复，结束时 docker compose down -v，只能在专用测试环境运行
	bash docs/testing/e2e/e2e-docker-postgres.sh

run-console: package ## 本地启动 Console（8080）
	java -jar magicops-console/target/magicops-console-*.jar

run-runtime: package ## 本地启动 Runtime（8081）
	java -jar magicops-runtime/target/magicops-runtime-*.jar

lint: ## 仓库约定检查：文档引用的路径和链接、测试示例、backlog 表取值、Java 包布局
	python3 scripts/check_repo.py

check-trace: ## 变更留痕检查：make check-trace BASE=main，按相对 BASE 的全部改动判定计划与日记
	@test -n "$(BASE)" || { echo "用法: make check-trace BASE=<ref>"; exit 2; }
	python3 scripts/check_change_trace.py --self-test
	python3 scripts/check_change_trace.py --base "$(BASE)"
