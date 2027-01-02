; Look of the Windows setup (GPW-221). electron-builder includes this file in its own NSIS script.
; The team of the current sprint is here and in apps/landing/src/content/team: change both together.

!include nsDialogs.nsh

!ifndef BUILD_UNINSTALLER
  !define MUI_FINISHPAGE_TITLE "$(finishTitle)"
  !define MUI_FINISHPAGE_TEXT "$(finishText)"
  !define MUI_FINISHPAGE_RUN_TEXT "$(finishRun)"
!else
  ; The titles of the uninstaller have the name of the app, and "Subastas en vivo QA" needs a third line.
  !define MUI_WELCOMEPAGE_TITLE_3LINES
  !define MUI_FINISHPAGE_TITLE_3LINES
!endif

!macro customHeader
  !ifndef BUILD_UNINSTALLER
    LangString welcomeText 3082 "Puja en tiempo real desde tu computadora."
    LangString welcomeGroup 3082 "Grupo 2 · Programación Web"
    LangString roleJoel 3082 "Scrum Master y DevOps"
    LangString roleJulian 3082 "Product Owner y análisis de negocio"
    LangString roleJhon 3082 "UX/UI y Frontend"
    LangString roleSteven 3082 "Tech Lead, Backend y arquitectura"
    LangString welcomeNext 3082 "No necesitas la contraseña de administrador."
    LangString finishTitle 3082 "¡Listo para pujar!"
    LangString finishText 3082 "${PRODUCT_NAME} ya está en tu computadora.$\r$\n$\r$\nLa encuentras en el menú Inicio y en el escritorio."
    LangString finishRun 3082 "Abrir ${PRODUCT_NAME}"

    LangString welcomeText 1033 "Bid in real time from your computer."
    LangString welcomeGroup 1033 "Group 2 · Web Programming"
    LangString roleJoel 1033 "Scrum Master and DevOps"
    LangString roleJulian 1033 "Product Owner and Business Analyst"
    LangString roleJhon 1033 "UX/UI and Frontend"
    LangString roleSteven 1033 "Tech Lead, Backend and Architect"
    LangString welcomeNext 1033 "You do not need the administrator password."
    LangString finishTitle 1033 "Ready to bid!"
    LangString finishText 1033 "${PRODUCT_NAME} is now on your computer.$\r$\n$\r$\nFind it in the Start menu and on the desktop."
    LangString finishRun 1033 "Open ${PRODUCT_NAME}"
  !endif
!macroend

; The app is always for the current user, so the setup does not ask. If an older version was installed for
; everybody, the question stays.
!macro customInstallMode
  !ifndef BUILD_UNINSTALLER
    ${if} $hasPerMachineInstallation == "0"
      StrCpy $isForceCurrentInstall "1"
    ${endif}
  !endif
!macroend

; electron-builder keeps a copy of the setup (117 MB) for automatic updates, which this app does not have.
; It also removes the copy of an older version. RMDir removes the folder only if it is empty.
!macro customInstall
  Delete "$LOCALAPPDATA\${APP_INSTALLER_STORE_FILE}"
  RMDir "$LOCALAPPDATA\${APP_PACKAGE_NAME}-updater"
!macroend

!macro welcomeLabel TOP HEIGHT TEXT FONT COLOR
  ${NSD_CreateLabel} 120u ${TOP} 195u ${HEIGHT} "${TEXT}"
  Pop $0
  SetCtlColors $0 "${COLOR}" "FFFFFF"
  SendMessage $0 ${WM_SETFONT} ${FONT} 0
!macroend

!macro welcomeMember TOP NAME_AND_ROLE_TOP NAME ROLE
  !insertmacro welcomeLabel ${TOP} 9u "${NAME}" $welcomeBold "0B1530"
  !insertmacro welcomeLabel ${NAME_AND_ROLE_TOP} 9u "${ROLE}" $welcomeNormal "4A5670"
!macroend

; Same page as the welcome one of Modern UI, with the names in bold.
!macro customWelcomePage
  Var welcomeTitle
  Var welcomeBold
  Var welcomeNormal
  Var welcomeImage

  Page custom welcomeShow

  Function welcomeShow
    ${if} ${isUpdated}
      Abort
    ${endif}
    InitPluginsDir
    File "/oname=$PLUGINSDIR\modern-wizard.bmp" "${MUI_WELCOMEFINISHPAGE_BITMAP}"
    nsDialogs::Create 1044
    Pop $0
    SetCtlColors $0 "" "FFFFFF"
    CreateFont $welcomeTitle "Segoe UI" 16 700
    CreateFont $welcomeBold "Segoe UI" 9 700
    CreateFont $welcomeNormal "Segoe UI" 9 400

    ${NSD_CreateBitmap} 0u 0u 109u 193u ""
    Pop $0
    ${NSD_SetStretchedImage} $0 "$PLUGINSDIR\modern-wizard.bmp" $welcomeImage

    !insertmacro welcomeLabel 8u 18u "${PRODUCT_NAME}" $welcomeTitle "0B1530"
    !insertmacro welcomeLabel 28u 10u "$(welcomeText)" $welcomeNormal "4A5670"
    !insertmacro welcomeLabel 48u 10u "$(welcomeGroup)" $welcomeBold "8A5A00"
    !insertmacro welcomeMember 64u 73u "Joel Paredes" "$(roleJoel)"
    !insertmacro welcomeMember 87u 96u "Julián Guevara" "$(roleJulian)"
    !insertmacro welcomeMember 110u 119u "Jhon Ávila" "$(roleJhon)"
    !insertmacro welcomeMember 133u 142u "Steven Morales" "$(roleSteven)"
    !insertmacro welcomeLabel 172u 10u "$(welcomeNext)" $welcomeNormal "4A5670"

    Call welcomeHideFrame
    nsDialogs::Show
    Call welcomeShowFrame
    ${NSD_FreeImage} $welcomeImage
  FunctionEnd

  ; Modern UI hides the header and the line above the buttons in its own welcome page.
  Function welcomeHideFrame
    !insertmacro welcomeFrame ${SW_HIDE} ${SW_NORMAL}
  FunctionEnd
  Function welcomeShowFrame
    !insertmacro welcomeFrame ${SW_NORMAL} ${SW_HIDE}
  FunctionEnd
!macroend

!macro welcomeFrame FRAME FULL_LINE
  !insertmacro welcomeControl 1028 ${FRAME}
  !insertmacro welcomeControl 1256 ${FRAME}
  !insertmacro welcomeControl 1034 ${FRAME}
  !insertmacro welcomeControl 1035 ${FRAME}
  !insertmacro welcomeControl 1036 ${FRAME}
  !insertmacro welcomeControl 1037 ${FRAME}
  !insertmacro welcomeControl 1038 ${FRAME}
  !insertmacro welcomeControl 1039 ${FRAME}
  !insertmacro welcomeControl 1045 ${FULL_LINE}
!macroend

!macro welcomeControl ID STATE
  GetDlgItem $1 $HWNDPARENT ${ID}
  ShowWindow $1 ${STATE}
!macroend
