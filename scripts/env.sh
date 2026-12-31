#!/usr/bin/env bash
# 本项目开发环境切换（Git Bash）：把 JAVA_HOME 指向 JDK 21。
# 用法：source scripts/env.sh
export JAVA_HOME="D:/Java/jdk21"
export PATH="$JAVA_HOME/bin:$PATH"
java -version 2>&1 | head -1
mvn -version 2>&1 | grep "Java version" || true
