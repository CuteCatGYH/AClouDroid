@echo off
setlocal enabledelayedexpansion

set "ARCH=%~1"
if not defined ARCH set "ARCH=x64"
if /i not "%ARCH%"=="x64" if /i not "%ARCH%"=="x86" (
    echo Usage: build.bat [x64^|x86]
    exit /b 2
)

set "SCRIPT_DIR=%~dp0"
set "VSWHERE=%ProgramFiles(x86)%\Microsoft Visual Studio\Installer\vswhere.exe"

if not exist "%VSWHERE%" (
    echo Error: vswhere.exe not found at "%VSWHERE%".
    echo Please install Visual Studio with the Desktop development with C++ workload.
    exit /b 1
)

set "VSINSTALL="
for /f "usebackq delims=" %%i in (`""!VSWHERE!" -latest -prerelease -products * -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath"`) do set "VSINSTALL=%%i"
if defined VSINSTALL goto :found_vs
for /f "usebackq delims=" %%i in (`""!VSWHERE!" -latest -prerelease -products * -property installationPath"`) do set "VSINSTALL=%%i"

:found_vs

if not defined VSINSTALL (
    echo Error: Visual Studio C++ build tools not found.
    exit /b 1
)

if /i "%ARCH%"=="x86" (
    set "VCVARS=%VSINSTALL%\VC\Auxiliary\Build\vcvarsamd64_x86.bat"
    if not exist "!VCVARS!" set "VCVARS=%VSINSTALL%\VC\Auxiliary\Build\vcvars32.bat"
    set "LIB_SUB=x86"
    set "OBJ_DIR=obj_x86"
    set "OUT_EXE=anisette-server-x86.exe"
) else (
    set "VCVARS=%VSINSTALL%\VC\Auxiliary\Build\vcvars64.bat"
    set "LIB_SUB=x64"
    set "OBJ_DIR=obj"
    set "OUT_EXE=anisette-server.exe"
)

if not exist "%VCVARS%" (
    echo Error: %VCVARS% not found.
    exit /b 1
)

call "%VCVARS%" >nul
if errorlevel 1 (
    echo Error: Failed to initialize MSVC %ARCH% environment.
    exit /b 1
)

set "NEED_MSVC_ENV=0"
where cl.exe >nul 2>&1
if errorlevel 1 set "NEED_MSVC_ENV=1"
if /i "%ARCH%"=="x86" if /i not "%VSCMD_ARG_TGT_ARCH%"=="x86" set "NEED_MSVC_ENV=1"
if /i "%ARCH%"=="x64" if /i not "%VSCMD_ARG_TGT_ARCH%"=="x64" set "NEED_MSVC_ENV=1"

if "%NEED_MSVC_ENV%"=="1" (
    rem Minimal Build Tools installs may omit vsdevcmd\ext\vcvars.bat; add VC\Tools\MSVC manually.
    set "VCVER="
    if exist "%VSINSTALL%\VC\Auxiliary\Build\Microsoft.VCToolsVersion.default.txt" (
        set /p VCVER=<"%VSINSTALL%\VC\Auxiliary\Build\Microsoft.VCToolsVersion.default.txt"
    )
    if not defined VCVER (
        for /f "delims=" %%d in ('dir /b /ad /o-n "%VSINSTALL%\VC\Tools\MSVC" 2^>nul') do (
            if not defined VCVER set "VCVER=%%d"
        )
    )
    if defined VCVER (
        set "MSVC_DIR=%VSINSTALL%\VC\Tools\MSVC\!VCVER!"
        set "CL_BIN="
        if /i "%ARCH%"=="x86" (
            if exist "!MSVC_DIR!\bin\Hostx64\x86\cl.exe" set "CL_BIN=!MSVC_DIR!\bin\Hostx64\x86"
            if not defined CL_BIN if exist "!MSVC_DIR!\bin\Hostx86\x86\cl.exe" set "CL_BIN=!MSVC_DIR!\bin\Hostx86\x86"
        ) else (
            if exist "!MSVC_DIR!\bin\Hostx64\x64\cl.exe" set "CL_BIN=!MSVC_DIR!\bin\Hostx64\x64"
        )
        if defined CL_BIN (
            set "PATH=!CL_BIN!;!PATH!"
            set "INCLUDE=!MSVC_DIR!\include;!INCLUDE!"
            set "LIB=!MSVC_DIR!\lib\%LIB_SUB%;!LIB!"
        )
    )
)

where cl.exe >nul 2>&1
if errorlevel 1 (
    echo Error: cl.exe not found after initializing MSVC environment.
    exit /b 1
)

pushd "%SCRIPT_DIR%"
if not exist "%OBJ_DIR%" mkdir "%OBJ_DIR%"

echo Building %OUT_EXE% (%ARCH%, C++17)...
cl.exe /nologo /std:c++17 /O2 /EHsc /W4 /utf-8 /DUNICODE /D_UNICODE ^
    /Fo%OBJ_DIR%\ ^
    /Fe:%OUT_EXE% ^
    src\main.cpp src\config.cpp src\anisette.cpp src\http_server.cpp src\tls.cpp ^
    ws2_32.lib iphlpapi.lib bcrypt.lib advapi32.lib shell32.lib ole32.lib secur32.lib crypt32.lib version.lib

set "RC=%ERRORLEVEL%"
popd

if not "%RC%"=="0" (
    echo Build failed with exit code %RC%.
    exit /b %RC%
)

echo Build succeeded: %SCRIPT_DIR%%OUT_EXE%
exit /b 0
