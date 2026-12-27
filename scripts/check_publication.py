"""Check the files selected by Git for accidental private material and broken navigation.

Requires only Python's standard library. Matching secret values are never printed.
"""
from __future__ import annotations

import ast
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from urllib.parse import unquote
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
IGNORE_DIRS = {'.git', 'node_modules', 'target', 'dist', '__pycache__', '.venv',
               '.work', 'evidence', 'screenshots', '.cache'}
FORBIDDEN_NAMES = {'passwd', '.deepseek_key', '.env', '.npmrc', 'credentials',
                   'jwt-secret.txt', 'id_rsa', 'id_ed25519'}
FORBIDDEN_SUFFIXES = {'.zip', '.rar', '.7z', '.gz', '.jar', '.war', '.exe', '.dll',
                      '.docx', '.log', '.jtl', '.pid', '.pem', '.key', '.p12', '.pfx'}
BINARY_SUFFIXES = {'.pdf', '.png', '.jpg', '.jpeg', '.webp', '.ico'}
RULES = {
    'API key': re.compile(r'\bsk-[A-Za-z0-9_-]{24,}\b'),
    'GitHub token': re.compile(r'\b(?:gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{30,})\b'),
    'AWS access key': re.compile(r'\b(?:AKIA|ASIA)[A-Z0-9]{16}\b'),
    'private key': re.compile(r'-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----'),
    'JWT literal': re.compile(r'\beyJ[A-Za-z0-9_-]{15,}\.[A-Za-z0-9_-]{15,}\.[A-Za-z0-9_-]{15,}\b'),
    'student identifier': re.compile(r'(?<!\d)5\d{11}(?!\d)'),
    'personal Windows path': re.compile(r'(?i)\b[A-Z]:[\\/]Users[\\/][^\\/\s`\'\"]+'),
    'personal Unix path': re.compile(r'/(?:Users|home)/[A-Za-z0-9_.-]+/'),
    'embedded URL credential': re.compile(r'https?://[^\s/@:]+:[^\s/@]+@'),
}

def selected_files() -> list[Path]:
    probe = subprocess.run(['git', 'rev-parse', '--show-toplevel'], cwd=ROOT,
                           capture_output=True, text=True, encoding='utf-8')
    if probe.returncode == 0 and Path(probe.stdout.strip()).resolve() == ROOT.resolve():
        result = subprocess.run(['git', '-c', 'core.quotepath=false', 'ls-files',
                                 '--cached', '--others', '--exclude-standard', '-z'],
                                cwd=ROOT, capture_output=True, check=True)
        return sorted({ROOT / name.decode('utf-8') for name in result.stdout.split(b'\0') if name})
    found = []
    for base, dirs, names in os.walk(ROOT):
        dirs[:] = [name for name in dirs if name not in IGNORE_DIRS]
        found.extend(Path(base) / name for name in names)
    return sorted(found)

def main() -> int:
    errors = []
    files = selected_files()
    selected = {p.resolve() for p in files}
    for p in files:
        rel = p.relative_to(ROOT).as_posix()
        if p.is_symlink():
            errors.append(f'{rel}: links require manual review')
            continue
        if not p.is_file():
            errors.append(f'{rel}: selected file is missing')
            continue
        if p.name in FORBIDDEN_NAMES or p.suffix.lower() in FORBIDDEN_SUFFIXES:
            errors.append(f'{rel}: forbidden private/generated file')
        if p.name.startswith('.env') and p.name != '.env.example':
            errors.append(f'{rel}: private environment file')
        if any(part in IGNORE_DIRS | {'.agents', '.idea', '.vscode'} for part in p.relative_to(ROOT).parts):
            errors.append(f'{rel}: private/generated directory')
        if p.stat().st_size > 10 * 1024 * 1024:
            errors.append(f'{rel}: large file requires manual review')
        raw = p.read_bytes()
        if p.suffix.lower() in BINARY_SUFFIXES:
            if p.suffix.lower() == '.pdf':
                if not re.fullmatch(r'assignments/assignment(?:0[1-9]|1[0-2])\.pdf', rel):
                    errors.append(f'{rel}: PDF outside the approved original assignments')
                if not raw.startswith(b'%PDF-'):
                    errors.append(f'{rel}: invalid PDF header')
            elif 'bookstore-frontend/public/' not in rel:
                errors.append(f'{rel}: image outside reviewed frontend assets')
            continue
        try:
            text = raw.decode('utf-8-sig')
        except UnicodeDecodeError:
            errors.append(f'{rel}: unreviewed non-UTF-8 file')
            continue
        for label, pattern in RULES.items():
            for match in pattern.finditer(text):
                line = text.count('\n', 0, match.start()) + 1
                errors.append(f'{rel}:{line}: {label} (value omitted)')
        try:
            if p.suffix == '.json':
                json.loads(text)
            elif p.suffix == '.py':
                ast.parse(text, filename=rel)
            elif p.suffix in {'.xml', '.jmx'}:
                ET.fromstring(text)
        except (ValueError, SyntaxError, ET.ParseError) as exc:
            errors.append(f'{rel}: invalid {p.suffix} ({type(exc).__name__})')
        if p.suffix == '.md':
            for target in re.findall(r'!?\[[^\]]*\]\(([^)]+)\)', text):
                if re.match(r'(?:https?://|mailto:|#)', target):
                    continue
                local = unquote(target.split('#', 1)[0])
                destination = (p.parent / local).resolve()
                if not destination.is_relative_to(ROOT.resolve()):
                    errors.append(f'{rel}: document link leaves the repository')
                elif not destination.exists():
                    errors.append(f'{rel}: broken local document link: {local}')
                elif destination.is_file() and destination not in selected:
                    errors.append(f'{rel}: document link points to an unpublished file: {local}')
    for i in range(1, 13):
        for required in [f'assignments/assignment{i:02}.pdf', f'labs/assignment{i:02}/README.md']:
            if (ROOT / required).resolve() not in selected:
                errors.append(f'{required}: missing required assignment material')
    pdf_count = sum(p.suffix.lower() == '.pdf' for p in files)
    if pdf_count != 12:
        errors.append(f'Expected 12 original assignment PDFs, found {pdf_count}')
    if errors:
        print('\n'.join(errors))
        print(f'FAIL: {len(errors)} issue(s); no matching secret values were printed.')
        return 1
    print(f'PASS: {len(files)} files, 12 original PDFs, UTF-8 source, structured files and document links checked.')
    return 0

if __name__ == '__main__':
    sys.exit(main())
