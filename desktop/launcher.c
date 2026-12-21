#include <windows.h>
#include <wchar.h>

// Localiza o runtime junto ao executável, inclusive em pastas com espaços.
int WINAPI wWinMain(HINSTANCE instance, HINSTANCE prev, PWSTR args, int show) {
    wchar_t dir[MAX_PATH], java[MAX_PATH];
    DWORD len = GetModuleFileNameW(NULL,dir,MAX_PATH);
    if (len && len < MAX_PATH-25) {
        *wcsrchr(dir,L'\\') = 0;
        swprintf(java,MAX_PATH,L"%ls\\runtime\\bin\\javaw.exe",dir);
        wchar_t cmd[] = L"javaw.exe -Djava.net.preferIPv4Stack=true -Dfile.encoding=UTF-8 -jar smash.jar";
        STARTUPINFOW si = { .cb = sizeof(si) };
        PROCESS_INFORMATION pi;
        if (CreateProcessW(java,cmd,NULL,NULL,FALSE,0,NULL,dir,&si,&pi)) {
            CloseHandle(pi.hThread);
            CloseHandle(pi.hProcess);
            return 0;
        }
    }
    MessageBoxW(NULL,L"Extraia o ZIP completo em uma pasta local e mantenha o runtime junto ao jogo.",
                L"S.M.A.S.H.",MB_ICONERROR);
    return 1;
}
