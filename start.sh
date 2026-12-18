#!/bin/bash
# LIGHT STUDIO 摄影工作室管理系统（Java 版）· 一键启动
# 用法：./start.sh        启动并打开浏览器
#       ./start.sh stop   停止服务

set -e
cd "$(dirname "$0")"

PORT=8081
JAR="target/photostudio-0.0.1-SNAPSHOT.jar"

if [ "$1" = "stop" ]; then
  PIDS=$(lsof -nP -iTCP:$PORT -sTCP:LISTEN -t 2>/dev/null || true)
  if [ -n "$PIDS" ]; then echo "$PIDS" | xargs kill; echo "已停止服务（端口 $PORT）"; else echo "服务未在运行"; fi
  exit 0
fi

# 1) 检查 MySQL 是否可连
if ! /usr/local/mysql/bin/mysql -uroot -p'Bl19940923!' -e "use lightstudio" >/dev/null 2>&1; then
  echo "[错误] 连不上 MySQL 或 lightstudio 库不存在。"
  echo "       1. 启动 MySQL（系统设置里打开，或 brew services start mysql）"
  echo "       2. 首次使用先建库：/usr/local/mysql/bin/mysql -uroot -p < sql/schema.sql"
  exit 1
fi

# 2) 已在运行则直接打开浏览器
if lsof -nP -iTCP:$PORT -sTCP:LISTEN -t >/dev/null 2>&1; then
  echo "服务已在运行：http://localhost:$PORT/login"
  open "http://localhost:$PORT/login"
  exit 0
fi

# 3) 打包（jar 不存在或源码更新过才重新打）
if [ ! -f "$JAR" ] || [ -n "$(find src pom.xml -newer "$JAR" -print -quit 2>/dev/null)" ]; then
  echo "检测到源码改动，开始打包……"
  export JAVA_HOME=$(/usr/libexec/java_home -v 25)
  /Users/briyannebao/apache-maven-3.9.16/bin/mvn -q -DskipTests package
fi

# 4) 后台启动
export JAVA_HOME=$(/usr/libexec/java_home -v 25)
nohup "$JAVA_HOME/bin/java" -jar "$JAR" > /tmp/photostudio.log 2>&1 &
echo "正在启动（日志：/tmp/photostudio.log）……"

for i in $(seq 1 40); do
  if curl -s -m 2 -o /dev/null "http://localhost:$PORT/login"; then
    echo "启动成功：http://localhost:$PORT/login"
    open "http://localhost:$PORT/login"
    exit 0
  fi
  sleep 1
done

echo "[错误] 启动超时，请查看日志：tail -50 /tmp/photostudio.log"
exit 1
