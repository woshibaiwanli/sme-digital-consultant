@echo off
rem 本项目开发环境切换（CMD）：把 JAVA_HOME 指向 JDK 21。
rem 用法：call scripts\env.cmd
set "JAVA_HOME=D:\Java\jdk21"
set "PATH=%JAVA_HOME\bin;%PATH%"
java -version
