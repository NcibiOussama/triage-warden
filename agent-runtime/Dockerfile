FROM python:3.15-slim
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1
# Install the security fixes published since the base image was built.
# hadolint ignore=DL3005
RUN apt-get update && apt-get upgrade -y && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY requirements.txt .
# --require-hashes: pip refuses any package whose content is not the one we locked.
RUN pip install --no-cache-dir --require-hashes -r requirements.txt
COPY app app
# A numeric user id: Kubernetes and Docker can check it is not root.
RUN useradd --system --uid 10001 --no-create-home app
USER 10001:10001
EXPOSE 8000
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
