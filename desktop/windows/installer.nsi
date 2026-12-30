; Instalator dla jednego użytkownika, bez praw administratora. Uruchamia go build.sh.
Unicode true
ManifestDPIAware true
RequestExecutionLevel user
SetCompressor /SOLID lzma
!include MUI2.nsh
!include WinVer.nsh
!include x64.nsh

!define UNINSTALL "Software\Microsoft\Windows\CurrentVersion\Uninstall\Karteczki"
!define RUN "Software\Microsoft\Windows\CurrentVersion\Run"

Name "Karteczki"
OutFile "${FILES}\karteczki-${VERSION}-setup.exe"
InstallDir "$LOCALAPPDATA\Programs\Karteczki"
VIProductVersion "${VERSION}.0"
VIAddVersionKey ProductName "Karteczki"
VIAddVersionKey FileDescription "Karteczki"
VIAddVersionKey FileVersion "${VERSION}"
VIAddVersionKey LegalCopyright "Artur Wronowski"

!define MUI_ICON "${FILES}\icon.ico"
!define MUI_UNICON "${FILES}\icon.ico"
!define MUI_COMPONENTSPAGE_NODESC
!define MUI_FINISHPAGE_RUN "$INSTDIR\Karteczki.exe"
!insertmacro MUI_PAGE_COMPONENTS
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"
!insertmacro MUI_LANGUAGE "Polish"

LangString RUNNING ${LANG_POLISH} "Karteczki są uruchomione. Wybierz Zakończ z menu ikony w zasobniku i spróbuj ponownie."
LangString RUNNING ${LANG_ENGLISH} "The app is running. Choose Quit from its tray icon menu and try again."
LangString OLD ${LANG_POLISH} "Karteczki wymagają 64-bitowego Windows 10 lub 11."
LangString OLD ${LANG_ENGLISH} "This app needs 64-bit Windows 10 or 11."
LangString APP ${LANG_POLISH} "Program"
LangString APP ${LANG_ENGLISH} "Application"
LangString AUTOSTART ${LANG_POLISH} "Uruchamiaj razem z Windows (w zasobniku)"
LangString AUTOSTART ${LANG_ENGLISH} "Start with Windows (in the tray)"
LangString DESKTOP ${LANG_POLISH} "Skrót na pulpicie"
LangString DESKTOP ${LANG_ENGLISH} "Desktop shortcut"

; Usuwa sam program; notatki są w $LOCALAPPDATA\karteczki. Działającego pliku .exe Windows nie pozwala usunąć.
!macro RemoveProgram
    retry:
    ClearErrors
    Delete "$INSTDIR\Karteczki.exe"
    IfErrors 0 gone
        MessageBox MB_RETRYCANCEL|MB_ICONEXCLAMATION "$(RUNNING)" /SD IDCANCEL IDRETRY retry
        Abort
    gone:
    RMDir /r "$INSTDIR\app"
    RMDir /r "$INSTDIR\runtime"
!macroend

Function .onInit
    ${IfNot} ${AtLeastWin10}
    ${OrIfNot} ${RunningX64}
        MessageBox MB_ICONSTOP "$(OLD)" /SD IDOK
        Abort
    ${EndIf}
FunctionEnd

Section "$(APP)"
    SectionIn RO
    !insertmacro RemoveProgram
    SetOutPath "$INSTDIR"
    File "${FILES}\Karteczki.exe"
    File /r "${FILES}\app"
    File /r "${FILES}\runtime"
    WriteUninstaller "$INSTDIR\Uninstall.exe"
    CreateShortcut "$SMPROGRAMS\Karteczki.lnk" "$INSTDIR\Karteczki.exe"
    WriteRegStr HKCU "${UNINSTALL}" DisplayName "Karteczki"
    WriteRegStr HKCU "${UNINSTALL}" DisplayVersion "${VERSION}"
    WriteRegStr HKCU "${UNINSTALL}" DisplayIcon "$INSTDIR\Karteczki.exe"
    WriteRegStr HKCU "${UNINSTALL}" Publisher "Artur Wronowski"
    WriteRegStr HKCU "${UNINSTALL}" UninstallString '"$INSTDIR\Uninstall.exe"'
    WriteRegDWORD HKCU "${UNINSTALL}" NoModify 1
    WriteRegDWORD HKCU "${UNINSTALL}" NoRepair 1
SectionEnd

Section /o "$(AUTOSTART)"
    WriteRegStr HKCU "${RUN}" Karteczki '"$INSTDIR\Karteczki.exe" --tray'
SectionEnd

Section /o "$(DESKTOP)"
    CreateShortcut "$DESKTOP\Karteczki.lnk" "$INSTDIR\Karteczki.exe"
SectionEnd

Section Uninstall
    !insertmacro RemoveProgram
    Delete "$SMPROGRAMS\Karteczki.lnk"
    Delete "$DESKTOP\Karteczki.lnk"
    DeleteRegValue HKCU "${RUN}" Karteczki
    DeleteRegKey HKCU "${UNINSTALL}"
    Delete "$INSTDIR\Uninstall.exe"
    RMDir "$INSTDIR"
SectionEnd
