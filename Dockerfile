# syntax=docker/dockerfile:1
# Samadhan Setu — Free-Tier & Low-RAM Production Backend Image
# Multi-stage build with CPU-only PyTorch, optional pre-baked AI weights
# (DistilBERT + SBERT + YOLOv8n = ~349 MB on disk), dynamic $PORT, and 1 worker.
#
# Build flags:
#   PRELOAD_AI_MODELS=1  (default) pre-caches all 3 models into image for fast offline startup
#   PRELOAD_AI_MODELS=0  smaller image; downloads models on first boot / warmup
#
# Free-tier notes:
#   - 1 worker + CPU PyTorch + MALLOC_ARENA_MAX=2 keeps RAM much lower than --workers 4.
#   - Peak RAM during DistilBERT load is >512 MB (~613 MB measured locally before FastAPI overhead),
#     so target >=1–2 GB RAM (Google Cloud Run, Azure Container Apps, Modal, Oracle Cloud ARM VM).

ARG PRELOAD_AI_MODELS=1

# ── Stage 1: Build venv with CPU-only PyTorch & optional model preload ───────
FROM python:3.11-slim-bookworm AS builder

ARG PRELOAD_AI_MODELS
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PIP_NO_CACHE_DIR=1 \
    HF_HOME=/opt/hf_cache \
    SENTENCE_TRANSFORMERS_HOME=/opt/hf_cache \
    YOLO_CONFIG_DIR=/tmp/samadhan_ultralytics

RUN apt-get update && apt-get install -y --no-install-recommends \
    build-essential \
    libpq-dev \
    && rm -rf /var/lib/apt/lists/*

RUN python -m venv /opt/venv
ENV PATH="/opt/venv/bin:$PATH"

# Install CPU-only PyTorch & torchvision first so ultralytics/transformers
# do not pull multi-GB NVIDIA CUDA wheels from PyPI.
RUN pip install --upgrade pip && \
    pip install --index-url https://download.pytorch.org/whl/cpu torch torchvision

COPY backend/requirements.txt /tmp/requirements.txt
RUN pip install -r /tmp/requirements.txt

# Replace GUI opencv-python (pulled by ultralytics) with headless build so slim
# Linux servers do not require X11/libxcb shared libraries at build or runtime.
RUN pip uninstall -y opencv-python && pip install opencv-python-headless

RUN mkdir -p /opt/hf_cache /opt/yolo_cache && \
    if [ "$PRELOAD_AI_MODELS" = "1" ]; then \
      python -c "import os; \
from transformers import pipeline; \
from sentence_transformers import SentenceTransformer; \
from ultralytics import YOLO; \
pipeline('zero-shot-classification', model=os.getenv('CLASSIFICATION_MODEL_NAME', 'typeform/distilbert-base-uncased-mnli'), device=-1); \
SentenceTransformer(os.getenv('SBERT_MODEL_NAME', 'sentence-transformers/all-MiniLM-L6-v2')); \
YOLO('/opt/yolo_cache/yolov8n.pt')"; \
    fi

# ── Stage 2: Minimal runtime image ───────────────────────────────────────────
FROM python:3.11-slim-bookworm AS runtime

ARG PRELOAD_AI_MODELS
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PYTHONPATH=/app/backend \
    PATH="/opt/venv/bin:$PATH" \
    PORT=8000 \
    WEB_CONCURRENCY=1 \
    HF_HOME=/opt/hf_cache \
    SENTENCE_TRANSFORMERS_HOME=/opt/hf_cache \
    HF_HUB_OFFLINE=${PRELOAD_AI_MODELS} \
    TRANSFORMERS_OFFLINE=${PRELOAD_AI_MODELS} \
    YOLO_CONFIG_DIR=/tmp/samadhan_ultralytics \
    OMP_NUM_THREADS=1 \
    OPENBLAS_NUM_THREADS=1 \
    MKL_NUM_THREADS=1 \
    MALLOC_ARENA_MAX=2 \
    DISABLE_AI_WARMUP=0

# Minimal runtime system libs: PostgreSQL client lib, OpenCV/YOLOv8 deps, OpenMP, curl
RUN apt-get update && apt-get install -y --no-install-recommends \
    libpq5 \
    libgl1 \
    libglib2.0-0 \
    libgomp1 \
    libxcb1 \
    curl \
    ca-certificates \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app

COPY --from=builder /opt/venv /opt/venv
COPY --from=builder /opt/hf_cache /opt/hf_cache
COPY --from=builder /opt/yolo_cache /opt/yolo_cache
COPY backend /app/backend

RUN useradd -m -u 1000 appuser && \
    mkdir -p /app/backend/uploads /app/backend/.cache /app/backend/embeddings_cache && \
    if [ -f /opt/yolo_cache/yolov8n.pt ]; then \
      cp /opt/yolo_cache/yolov8n.pt /app/backend/.cache/yolov8n.pt; \
    fi && \
    rm -rf /opt/yolo_cache && \
    chown -R appuser:appuser /app /opt/hf_cache && \
    chmod -R u+rwX,go+rX /opt/hf_cache

USER appuser
WORKDIR /app/backend

EXPOSE 8000

HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=3 \
    CMD curl -fsS "http://127.0.0.1:${PORT:-8000}/health" || exit 1

CMD ["sh", "-c", "exec uvicorn app.main:app --host 0.0.0.0 --port ${PORT:-8000} --workers ${WEB_CONCURRENCY:-1}"]
