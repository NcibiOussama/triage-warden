# Agent runtime

The Python service that will run the AI agent. For now it only answers
`GET /health`.

## Run it

From the repository root, `docker compose up --build --wait` starts it with the
other two applications.

## Test it

The requirement files are locked for Linux, so run the tests in a Linux
container. This works the same on Windows, macOS and Linux:

```bash
docker run --rm -v "$PWD:/w:ro" -w /w -e PYTHONDONTWRITEBYTECODE=1 python:3.12-slim sh -c "
  pip install --quiet --require-hashes -r requirements.txt -r requirements-dev.txt &&
  pytest -p no:cacheprovider && ruff check --no-cache . && ruff format --check --no-cache ."
```

## Change a dependency

`requirements.in` and `requirements-dev.in` list the direct dependencies.
`requirements.txt` and `requirements-dev.txt` are generated from them: they pin
every package, direct or not, with its hash, so `pip` refuses a package that
was changed after we locked it.

Rebuild them on Linux, because that is where the service runs:

```bash
docker run --rm -v "$PWD:/w" -w /w python:3.12-slim sh -c "
  pip install --quiet pip-tools &&
  pip-compile --quiet --generate-hashes --strip-extras -o requirements.txt requirements.in &&
  pip-compile --quiet --generate-hashes --strip-extras -o requirements-dev.txt requirements-dev.in"
```
