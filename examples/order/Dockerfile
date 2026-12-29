# The Python workers of the order process. The build context is clients/python; this folder is the extra context "example".
FROM python:3.14-slim
RUN useradd --uid 10001 --create-home app
WORKDIR /app
COPY pyproject.toml README.md ./
COPY src src
RUN pip install --no-cache-dir --root-user-action=ignore ".[redis,kafka,rabbitmq,activemq]"
COPY --from=example worker.py .
USER 10001
ENTRYPOINT ["python", "-u", "worker.py"]
