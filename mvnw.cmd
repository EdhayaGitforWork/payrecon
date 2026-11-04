@REM ----------------------------------------------------------------------------
@REM PayRecon Local Maven Runner Wrapper
@REM ----------------------------------------------------------------------------
@echo off
setlocal

set MVN_EXEC="C:\Program Files\maven-mvnd-1.0.6-windows-amd64\mvn\bin\mvn.cmd"
if exist %MVN_EXEC% (
    %MVN_EXEC% %*
) else (
    mvn %*
)
