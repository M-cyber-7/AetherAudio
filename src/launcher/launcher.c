/*
 * Aether Audio.exe - a small Windows starter with the whole app inside.
 *
 * build-exe.bat compiles this file and then appends AetherAudio.jar to the end of the .exe. A jar is a zip file, and
 * Java reads a zip from its end, so "javaw -jar AetherAudio.exe" runs the app straight out of the .exe: one file,
 * about the size of the jar. It uses the Java installed on the computer (11 or newer), so nothing else is bundled.
 *
 * Java is looked for in JAVA_HOME first, then on PATH.
 */
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <shellapi.h>
#include <wchar.h>

static const wchar_t *TITLE = L"Aether Audio";

/* Asks to install Java and offers to open the download page. */
static void needJava(const wchar_t *why) {
    wchar_t text[1024];
    swprintf(text, 1024, L"%ls\n\nAether Audio needs Java 11 or newer (free, for example Temurin from adoptium.net).\n\n"
             L"Open the download page now?", why);
    if (MessageBoxW(NULL, text, TITLE, MB_YESNO | MB_ICONINFORMATION) == IDYES)
        ShellExecuteW(NULL, L"open", L"https://adoptium.net/temurin/releases/", NULL, NULL, SW_SHOWNORMAL);
}

/* Finds javaw.exe: JAVA_HOME\bin first, then PATH. Returns FALSE when there is none. */
static BOOL findJava(wchar_t *out, DWORD size) {
    wchar_t home[MAX_PATH];
    DWORD n = GetEnvironmentVariableW(L"JAVA_HOME", home, MAX_PATH);
    if (n > 0 && n < MAX_PATH) {
        swprintf(out, size, L"%ls\\bin\\javaw.exe", home);
        if (GetFileAttributesW(out) != INVALID_FILE_ATTRIBUTES) return TRUE;
    }
    return SearchPathW(NULL, L"javaw.exe", NULL, size, out, NULL) > 0;
}

int WINAPI wWinMain(HINSTANCE inst, HINSTANCE prev, PWSTR args, int show) {
    wchar_t self[MAX_PATH], java[MAX_PATH];
    if (!GetModuleFileNameW(NULL, self, MAX_PATH)) return 1;
    if (!findJava(java, MAX_PATH)) {
        needJava(L"Java was not found on this computer.");
        return 1;
    }

    /* "javaw" -jar "this.exe" plus any files given to the .exe (e.g. dropped onto its icon) */
    static wchar_t cmd[32768];
    swprintf(cmd, 32768, L"\"%ls\" -jar \"%ls\" %ls", java, self, args ? args : L"");

    STARTUPINFOW si = {sizeof si};
    PROCESS_INFORMATION pi;
    if (!CreateProcessW(NULL, cmd, NULL, NULL, FALSE, 0, NULL, NULL, &si, &pi)) {
        needJava(L"Java could not be started.");
        return 1;
    }
    /* Java older than 11 stops at once with an error; a working app keeps running */
    DWORD code = 0;
    if (WaitForSingleObject(pi.hProcess, 4000) == WAIT_OBJECT_0 && GetExitCodeProcess(pi.hProcess, &code) && code != 0)
        needJava(L"The Java on this computer could not open the app. It is probably older than version 11.");
    CloseHandle(pi.hThread);
    CloseHandle(pi.hProcess);
    return 0;
}
