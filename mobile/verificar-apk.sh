#!/usr/bin/env bash
# Comprueba que un APK se puede publicar como actualización de la app instalada.
# Uso (Git Bash, desde la raíz):  bash mobile/verificar-apk.sh <apk nuevo> <apk publicado antes>
# Revisa: no depurable, sin HTTP, mismo applicationId, misma firma y versionCode mayor.
set -u
nuevo="${1:?falta el APK nuevo}"; previo="${2:?falta el APK anterior}"
sdk="${ANDROID_HOME:-$HOME/AppData/Local/Android/Sdk}"
bt="$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)"
export JAVA_HOME="${JAVA_HOME:-/c/Program Files/Android/Android Studio/jbr}"
aapt() { "$bt/aapt2.exe" "$@"; }
firma() { "$JAVA_HOME/bin/java" -jar "$bt/lib/apksigner.jar" verify --print-certs "$1" 2>/dev/null | sed -n 's/.*SHA-256 digest: //p' | head -1; }
dato() { aapt dump badging "$1" | sed -n "s/^package:.* $2='\([^']*\)'.*/\1/p"; }
fallos=0
revisar() { if [ "$2" = "si" ]; then echo "OK    $1"; else echo "FALLA $1"; fallos=$((fallos + 1)); fi; }

id_n="$(aapt dump badging "$nuevo" | sed -n "s/^package: name='\([^']*\)'.*/\1/p")"
id_p="$(aapt dump badging "$previo" | sed -n "s/^package: name='\([^']*\)'.*/\1/p")"
vc_n="$(dato "$nuevo" versionCode)"; vc_p="$(dato "$previo" versionCode)"
f_n="$(firma "$nuevo")"; f_p="$(firma "$previo")"

aapt dump badging "$nuevo" | grep -q '^application-debuggable' && r=no || r=si
revisar "no es depurable (application-debuggable=false)" $r
aapt dump xmltree --file res/xml/network_security_config.xml "$nuevo" 2>/dev/null | grep -q '10\.0\.2\.2' && r=no || r=si
revisar "no permite HTTP hacia el equipo de desarrollo" $r
[ -n "$id_n" ] && [ "$id_n" = "$id_p" ] && r=si || r=no
revisar "mismo applicationId ($id_n)" $r
[ -n "$f_n" ] && [ "$f_n" = "$f_p" ] && r=si || r=no
revisar "misma firma que el APK anterior" $r
[ "${vc_n:-0}" -gt "${vc_p:-0}" ] && r=si || r=no
revisar "versionCode mayor ($vc_p -> $vc_n)" $r
[ "$fallos" -eq 0 ] && echo "Se puede publicar" || { echo "NO publicar: $fallos problema(s)"; exit 1; }
