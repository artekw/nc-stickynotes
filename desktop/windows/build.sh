#!/bin/sh
# Składa instalator dla Windows na Linuksie: jpackage umie to tylko w samym Windows.
# Użycie: desktop/windows/build.sh KATALOG_JDK_DLA_WINDOWS
# Potrzebne: JDK 21 dla Windows x64 (rozpakowane, ta sama wersja co lokalne), nsis, node, imagemagick, unzip.
set -eu
jdk=$(realpath "$1")
cd "$(dirname "$0")/.."
out=$PWD/build/windows
version=$(sed -n 's/.*packageVersion = "\(.*\)"/\1/p' build.gradle.kts)

../gradlew -p .. -q -Pwindows :desktop:windowsJars

rm -rf "$out/runtime" "$out/tmp"
mkdir "$out/tmp"
"${JAVA_HOME:-$(dirname "$(dirname "$(realpath "$(command -v javac)")")")}/bin/jlink" --module-path "$jdk/jmods" --output "$out/runtime" \
    --add-modules java.desktop,java.logging,java.management,java.naming,java.sql,jdk.accessibility,jdk.crypto.ec,jdk.crypto.mscapi,jdk.localedata,jdk.unsupported \
    --include-locales en,pl --strip-debug --no-header-files --no-man-pages --compress zip-6

# Ten sam program startowy, który wstawia jpackage; w środku tylko ikona i opis.
unzip -q -j "$jdk/jmods/jdk.jpackage.jmod" classes/jdk/jpackage/internal/resources/jpackageapplauncherw.exe -d "$out/tmp" || [ $? = 1 ] # 1: nagłówek .jmod
convert icon.png -define icon:auto-resize=256,64,48,32,24,20,16 "$out/icon.ico"
npx -y resedit-cli@3.1.1 --in "$out/tmp/jpackageapplauncherw.exe" --out "$out/Karteczki.exe" --icon "1,$out/icon.ico" \
    --product-name Karteczki --file-description Karteczki --company-name "Artur Wronowski" \
    --product-version "$version.0" --file-version "$version.0"
{
    printf '[Application]\r\n'
    for jar in "$out"/app/*.jar; do printf 'app.classpath=$APPDIR\\%s\r\n' "$(basename "$jar")"; done
    printf 'app.mainclass=pl.karteczki.MainKt\r\n\r\n[JavaOptions]\r\njava-options=-Djpackage.app-version=%s\r\n' "$version"
} > "$out/app/Karteczki.cfg"

makensis -V2 -INPUTCHARSET UTF8 "-DVERSION=$version" "-DFILES=$out" windows/installer.nsi
ls -l "$out"/*-setup.exe
