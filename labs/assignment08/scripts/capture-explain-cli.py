"""Real screenshots of the mysql command-line client running EXPLAIN (assignment 8, criterion D).

Opens a classic console window (conhost.exe, code page 936 so Chinese renders), runs the mysql client
on a generated script, then captures that window with PrintWindow. Nothing is drawn or composed:
the PNG is exactly what the console shows. Requires Windows, the mysql client on PATH, and Pillow.

Output: docs/screenshots/01-mysql-cli-explain.png, 02-mysql-cli-explain-analyze.png
"""
import ctypes
import ctypes.wintypes as wt
import os
import shutil
import subprocess
import time
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT.parent / '.work'
SHOTS = ROOT / 'docs/screenshots'
DB = 'bookstore_assignment8_inventory'
RANGE = "WHERE category = '计算机科学' AND price BETWEEN 50 AND 100"

SCENES = {
    '01-mysql-cli-explain': ('-t', 180, 52, [
        "SELECT COUNT(*) AS total_books FROM books",
        "SELECT INDEX_NAME, SEQ_IN_INDEX, COLUMN_NAME, CARDINALITY FROM information_schema.STATISTICS "
        "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'books' AND INDEX_NAME = 'idx_books_category_price'",
        f"EXPLAIN SELECT id, title, author, price, stock FROM books {RANGE}",
        f"EXPLAIN SELECT id, category, price FROM books {RANGE}",
        f"EXPLAIN SELECT id, title, author, price, stock FROM books IGNORE INDEX (idx_books_category_price) {RANGE}",
    ]),
    # Vertical output (-E): the one-column tree plan would otherwise wrap inside table borders
    '02-mysql-cli-explain-analyze': ('-E', 180, 30, [
        f"EXPLAIN ANALYZE SELECT id, title, author, price, stock FROM books {RANGE}",
        f"EXPLAIN ANALYZE SELECT id, title, author, price, stock FROM books IGNORE INDEX (idx_books_category_price) {RANGE}",
    ]),
}

user32 = ctypes.WinDLL('user32', use_last_error=True)
gdi32 = ctypes.WinDLL('gdi32')
user32.SetProcessDPIAware()
EnumProc = ctypes.WINFUNCTYPE(wt.BOOL, wt.HWND, wt.LPARAM)


def find_window(title):
    found = []
    def callback(hwnd, _):
        buffer = ctypes.create_unicode_buffer(512)
        user32.GetWindowTextW(hwnd, buffer, 512)
        if user32.IsWindowVisible(hwnd) and buffer.value == title: found.append(hwnd)
        return True
    user32.EnumWindows(EnumProc(callback), 0)
    return found[0] if found else None


def capture(hwnd, path):
    rect = wt.RECT()
    user32.GetWindowRect(hwnd, ctypes.byref(rect))
    width, height = rect.right - rect.left, rect.bottom - rect.top
    window_dc = user32.GetWindowDC(hwnd)
    memory_dc = gdi32.CreateCompatibleDC(window_dc)
    bitmap = gdi32.CreateCompatibleBitmap(window_dc, width, height)
    gdi32.SelectObject(memory_dc, bitmap)
    assert user32.PrintWindow(hwnd, memory_dc, 2), 'PrintWindow failed'  # PW_RENDERFULLCONTENT

    class BITMAPINFOHEADER(ctypes.Structure):
        _fields_ = [('biSize', wt.DWORD), ('biWidth', wt.LONG), ('biHeight', wt.LONG), ('biPlanes', wt.WORD),
                    ('biBitCount', wt.WORD), ('biCompression', wt.DWORD), ('biSizeImage', wt.DWORD),
                    ('biXPelsPerMeter', wt.LONG), ('biYPelsPerMeter', wt.LONG), ('biClrUsed', wt.DWORD),
                    ('biClrImportant', wt.DWORD)]
    header = BITMAPINFOHEADER(ctypes.sizeof(BITMAPINFOHEADER), width, -height, 1, 32, 0, 0, 0, 0, 0, 0)
    pixels = ctypes.create_string_buffer(width * height * 4)
    gdi32.GetDIBits(memory_dc, bitmap, 0, height, pixels, ctypes.byref(header), 0)
    Image.frombuffer('RGB', (width, height), pixels, 'raw', 'BGRX', 0, 1).save(path)
    gdi32.DeleteObject(bitmap); gdi32.DeleteDC(memory_dc); user32.ReleaseDC(hwnd, window_dc)


def main():
    env = os.environ.copy()
    password = env.get('DB_PASSWORD')
    secret = ROOT.parent / 'passwd'
    if not password and secret.exists(): password = secret.read_text(encoding='utf-8-sig').strip()
    if not password: raise SystemExit('Set DB_PASSWORD (or assignment8/passwd outside deliverable).')
    env['MYSQL_PWD'] = password  # never on the command line, so it is not visible in the window
    mysql = shutil.which('mysql')
    if not mysql: raise SystemExit('mysql client not found on PATH')
    WORK.mkdir(exist_ok=True)
    SHOTS.mkdir(parents=True, exist_ok=True)
    for name, (layout, cols, lines, statements) in SCENES.items():
        script = WORK / f'{name}.sql'
        # Console code page 936 + client charset gbk: Chinese literals are sent and echoed correctly.
        script.write_bytes((';\n'.join(statements) + ';\n').encode('gbk'))
        title = f'A8-{name}'
        # A batch file avoids cmd /k quoting rules for the paths; the title is set only after mysql exits.
        batch = WORK / f'{name}.cmd'
        batch.write_bytes('\r\n'.join([
            '@echo off', 'chcp 936 >nul', f'mode con cols={cols} lines={lines}',
            f'echo ^> mysql -h 127.0.0.1 -uroot {layout} -v --default-character-set=gbk {DB} ^< {script.name}',
            f'"{mysql}" -h 127.0.0.1 -uroot {layout} -v --default-character-set=gbk {DB} < "{script}"',
            f'title {title}', '']).encode('gbk'))
        process = subprocess.Popen(['conhost.exe', 'cmd.exe', '/k', str(batch)], env=env)
        try:
            hwnd = None
            deadline = time.monotonic() + 20
            while time.monotonic() < deadline:
                time.sleep(1)
                hwnd = find_window(title)  # set only after mysql has exited
                if hwnd: break
            assert hwnd, 'console window not found: ' + title
            time.sleep(1)
            out = SHOTS / f'{name}.png'
            capture(hwnd, out)
            print('Saved', out)
        finally:
            subprocess.run(['taskkill', '/PID', str(process.pid), '/T', '/F'], capture_output=True)
            script.unlink(missing_ok=True)
            batch.unlink(missing_ok=True)


if __name__ == '__main__':
    main()
