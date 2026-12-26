# 게임 설명문 bge-m3 임베딩 배치, 서버(arm64)에서 직접 빌드한다
FROM python:3.12-slim

WORKDIR /app

# cron 로그에 진행이 바로 찍히게 출력 버퍼를 끈다
ENV PYTHONUNBUFFERED=1
ENV HF_HOME=/app/hf-cache

# CPU 전용 PyTorch 를 먼저 받는다, 기본 색인은 CUDA 판이라 이미지가 크다
COPY requirements.txt .
RUN pip install --no-cache-dir torch==2.12.1 --index-url https://download.pytorch.org/whl/cpu \
    && pip install --no-cache-dir -r requirements.txt

# cron 실행이 외부 모델 내려받기에 기대지 않도록 빌드 단계에서 bge-m3 를 이미지에 포함한다
RUN python -c "from sentence_transformers import SentenceTransformer; SentenceTransformer('BAAI/bge-m3', device='cpu')"

ENV HF_HUB_OFFLINE=1

COPY text_embedding/ text_embedding/
COPY tests/ tests/

ENTRYPOINT ["python", "-m", "text_embedding.main"]
