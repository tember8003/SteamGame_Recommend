# 게임 설명문 bge-m3 임베딩 배치, 서버(arm64)에서 직접 빌드한다
FROM python:3.12-slim

WORKDIR /app

# cron 로그에 진행이 바로 찍히게 출력 버퍼를 끈다
ENV PYTHONUNBUFFERED=1
ENV TEXT_EMBEDDING_MODEL=/app/model
ENV HF_HUB_OFFLINE=1

# CPU 전용 PyTorch 를 먼저 받는다, 기본 색인은 CUDA 판이라 이미지가 크다
COPY requirements.txt .
RUN pip install --no-cache-dir torch==2.12.1 --index-url https://download.pytorch.org/whl/cpu \
    && pip install --no-cache-dir -r requirements.txt

# 모델 내려받기 전에 비루트 사용자를 먼저 만들어 chown -R 로 모델 레이어가 중복 복사되는 것을 막는다
RUN useradd --create-home --shell /usr/sbin/nologin appuser \
    && mkdir -p /app/model \
    && chown -R appuser:appuser /app

USER appuser

# pytorch_model.bin 과 자동 변환 safetensors 중복 캐시를 지우고 모델 1벌만 /app/model 에 남긴다
RUN HF_HUB_OFFLINE=0 HF_HOME=/tmp/hf-cache python -c "from sentence_transformers import SentenceTransformer; SentenceTransformer('BAAI/bge-m3', device='cpu').save('/app/model')" \
    && rm -rf /tmp/hf-cache /home/appuser/.cache

COPY --chown=appuser:appuser text_embedding/ text_embedding/
COPY --chown=appuser:appuser tests/ tests/

HEALTHCHECK --interval=60s --timeout=5s --retries=3 \
    CMD python -c "import text_embedding" || exit 1

ENTRYPOINT ["python", "-m", "text_embedding.main"]
