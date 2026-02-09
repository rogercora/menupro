@echo off
set JAVA_HOME=C:\Program Files\Android\Android Studio\jbr
set PATH=%JAVA_HOME%\bin;%PATH%
echo Starting MesaDigital Server...
echo JAVA_HOME=%JAVA_HOME%
call gradlew.bat run
pause
