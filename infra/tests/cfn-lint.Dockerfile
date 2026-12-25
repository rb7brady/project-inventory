# AWS's template checker, at fixed versions. scripts/check.sh builds it once and then reuses it.
FROM python:3.13.18-slim-bookworm
RUN pip install --no-cache-dir --disable-pip-version-check --root-user-action=ignore cfn-lint==1.64.0
ENTRYPOINT ["cfn-lint"]
