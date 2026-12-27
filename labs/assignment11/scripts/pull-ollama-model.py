"""Pull an Ollama model into bookstore-assignment11-ollama, falling back to host registry download
when container DNS hits a local proxy fake-IP (198.18.0.0/15) rejected by Ollama's redirect guard.
"""
import argparse
import subprocess
import tempfile
from pathlib import Path

import requests


def model_installed(container, model):
    res = subprocess.run(['docker', 'exec', container, 'ollama', 'list'], capture_output=True, text=True)
    return res.returncode == 0 and model in res.stdout


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--container', default='bookstore-assignment11-ollama')
    parser.add_argument('--model', default='bge-m3')
    args = parser.parse_args()

    if model_installed(args.container, args.model):
        print(f'Ollama model {args.model} already installed.')
        return

    print(f'Attempting docker exec {args.container} ollama pull {args.model}...')
    pull = subprocess.run(['docker', 'exec', args.container, 'ollama', 'pull', args.model])
    if pull.returncode == 0 and model_installed(args.container, args.model):
        print(f'Pulled {args.model} via ollama pull.')
        return

    print('Direct ollama pull failed; downloading official GGUF blob via host network and importing via ollama create...')
    repo = args.model if '/' in args.model else f'library/{args.model}'
    name, tag = (repo.split(':', 1) if ':' in repo else (repo, 'latest'))
    manifest_url = f'https://registry.ollama.ai/v2/{name}/manifests/{tag}'
    resp = requests.get(
        manifest_url,
        headers={'Accept': 'application/vnd.docker.distribution.manifest.v2+json'},
        timeout=30,
    )
    resp.raise_for_status()
    manifest = resp.json()
    model_layer = next(layer for layer in manifest['layers'] if 'model' in layer['mediaType'])
    digest = model_layer['digest']

    with tempfile.TemporaryDirectory(prefix='ollama-import-') as tmp_dir:
        tmp = Path(tmp_dir)
        gguf = tmp / 'model.gguf'
        modelfile = tmp / 'Modelfile'
        modelfile.write_text('FROM /tmp/model.gguf\n', encoding='utf-8')

        blob_url = f'https://registry.ollama.ai/v2/{name}/blobs/{digest}'
        with requests.get(blob_url, stream=True, timeout=600) as r:
            r.raise_for_status()
            with open(gguf, 'wb') as f:
                for chunk in r.iter_content(chunk_size=4 * 1024 * 1024):
                    if chunk:
                        f.write(chunk)

        subprocess.run(['docker', 'cp', str(gguf), f'{args.container}:/tmp/model.gguf'], check=True)
        subprocess.run(['docker', 'cp', str(modelfile), f'{args.container}:/tmp/Modelfile'], check=True)
        subprocess.run(['docker', 'exec', args.container, 'ollama', 'create', args.model, '-f', '/tmp/Modelfile'], check=True)
        subprocess.run(['docker', 'exec', args.container, 'rm', '-f', '/tmp/model.gguf', '/tmp/Modelfile'], check=True)
        print(f'Successfully imported {args.model} into {args.container}.')


if __name__ == '__main__':
    main()
