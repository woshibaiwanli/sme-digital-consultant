#!/usr/bin/env bash
# 以"真实大模型"配置启动后端（配置来自不入库的 backend/.env.local）
# 用法：bash scripts/dev.sh          # 端口 18080 + H2 内存库（离线演示）
#       bash scripts/dev.sh mysql    # 使用 backend/.env.local 或默认 localhost:3306 的 MySQL
set -e
cd "$(dirname "$0")/../backend"
# 强制使用 JDK21（如需覆盖：SME_JAVA_HOME=/path/to/jdk bash scripts/dev.sh）
export JAVA_HOME="${SME_JAVA_HOME:-D:/Java/jdk21}"

if [ -f .env.local ]; then
  set -a; source .env.local; set +a
else
  echo "提示：backend/.env.local 不存在，将使用 Mock AI。复制 .env.example 后填入真实网关地址与 Key。"
fi

if [ "$1" = "mysql" ]; then
  exec mvn -B -q spring-boot:run -Dspring-boot.run.arguments="--server.port=${APP_PORT:-18080}"
else
  exec mvn -B -q spring-boot:run -Pdemo -Dspring-boot.run.arguments="--server.port=18080 --spring.datasource.url=jdbc:h2:mem:sme;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1 --spring.datasource.username=sa --spring.datasource.password= --spring.session.jdbc.initialize-schema=always"
fi
