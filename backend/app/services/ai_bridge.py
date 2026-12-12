"""
AI Bridge Service - Phase 1

Connects the backend to the AI services.
Single point of integration between backend and AI modules.
"""

import asyncio
import logging
import threading
import time
from typing import List, Dict, Any, Optional
from collections import namedtuple
from functools import lru_cache

from .complaint_clustering import cluster_complaints_by_text
from ..ai import classify_complaint as fallback_classify
from ..ai.priority import get_urgency_score

logger = logging.getLogger(__name__)

# Try to import sentence-transformers for similarity detection
SBERT_AVAILABLE = False
sbert_model = None

try:
    from sentence_transformers import SentenceTransformer
    import numpy as np
    SBERT_AVAILABLE = True
    logger.info("[AI Bridge] sentence-transformers available, ready to load model")
except Exception as e:
    logger.warning("[AI Bridge] sentence-transformers unavailable (%s) — using lexical fallback", e)
    SentenceTransformer = None
    np = None

# Try to import Phase-2 DistilBERT and YOLOv8 engines (graceful fallback if stubbed/blocked)
try:
    from ..ai import distilbert_classifier as _distilbert_mod
    distilbert_classifier = _distilbert_mod.distilbert_classifier
except Exception as e:
    logger.warning("[AI Bridge] DistilBERT classifier unavailable (%s) — using keyword fallback", e)
    _distilbert_mod = None
    distilbert_classifier = None

try:
    from ..ai import yolo_validator as _yolo_mod
    yolo_validator = _yolo_mod.yolo_validator
except Exception as e:
    logger.warning("[AI Bridge] YOLOv8 validator unavailable (%s) — visual validation disabled", e)
    _yolo_mod = None
    yolo_validator = None

_telemetry_lock = threading.Lock()
_telemetry: Dict[str, Any] = {
    "total_inferences": 0,
    "fallback_inferences": 0,
    "total_latency_ms": 0.0,
    "warming_up": False,
}


def _record_inference(latency_ms: float, is_fallback: bool) -> None:
    with _telemetry_lock:
        _telemetry["total_inferences"] += 1
        if is_fallback:
            _telemetry["fallback_inferences"] += 1
        _telemetry["total_latency_ms"] += max(0.0, float(latency_ms))


ComplaintWrapper = namedtuple("ComplaintWrapper", ["id", "description", "category", "ward"])


def _get_sbert_model():
    """Lazy-load the SBERT model on first use."""
    global sbert_model, SBERT_AVAILABLE
    if sbert_model is None and SBERT_AVAILABLE:
        try:
            logger.info("[AI Bridge] Loading SBERT model (first request may take time)...")
            sbert_model = SentenceTransformer('sentence-transformers/all-MiniLM-L6-v2')
            logger.info("[AI Bridge] SBERT model loaded!")
        except Exception as e:
            logger.warning("[AI Bridge] Failed to initialize SBERT model (%s) — falling back", e)
            SBERT_AVAILABLE = False
            AIBridge.sbert_available = False
            return None
    return sbert_model


@lru_cache(maxsize=512)
def _cached_encode(text: str):
    """BUG-12 FIX: Cache SBERT embeddings by text string.

    Previously every call to get_similar_complaints re-encoded all 50
    candidate texts from scratch.  Now each unique text is encoded at most
    once per process lifetime.  The cache is bounded at 512 entries to cap
    memory usage (~50 MB at MiniLM embedding size).
    """
    model = _get_sbert_model()
    if model is None:
        return None
    return model.encode(text, convert_to_numpy=True)


def _compute_similarity(new_embedding, existing_embeddings):
    """Compute cosine similarity between embeddings."""
    if not SBERT_AVAILABLE:
        return []
    new_norm = new_embedding / (np.linalg.norm(new_embedding) + 1e-9)
    existing_norms = existing_embeddings / (np.linalg.norm(existing_embeddings, axis=1, keepdims=True) + 1e-9)
    similarities = np.dot(existing_norms, new_norm)
    return similarities


class AIBridge:
    """
    Bridge service to connect the main Backend with AI services.
    Uses ML models when available, falls back to rule-based when not.
    """
    sbert_available: bool = SBERT_AVAILABLE

    @staticmethod
    def get_similar_complaints(
        new_text: str,
        existing_complaints: List[dict],
        threshold: float = 0.70,
    ) -> List[dict]:
        """Find semantically similar complaints using SBERT embeddings."""
        if not new_text or not existing_complaints:
            return []

        if not SBERT_AVAILABLE:
            return []

        t0 = time.perf_counter()
        try:
            model = _get_sbert_model()
            if model is None:
                _record_inference((time.perf_counter() - t0) * 1000.0, is_fallback=True)
                return []

            valid_complaints = [
                c for c in existing_complaints
                if c.get("id") is not None and c.get("text")
            ]

            if not valid_complaints:
                return []

            # BUG-12 FIX: use LRU-cached encode; avoids re-encoding repeated texts
            new_embedding = _cached_encode(new_text)
            if new_embedding is None:
                _record_inference((time.perf_counter() - t0) * 1000.0, is_fallback=True)
                return []
            existing_embeddings = np.stack([
                _cached_encode(c["text"]) for c in valid_complaints
            ])
            similarities = _compute_similarity(new_embedding, existing_embeddings)

            results = []
            for idx, score in enumerate(similarities):
                if score >= threshold:
                    results.append({
                        "complaint_id": valid_complaints[idx]["id"],
                        "similarity_score": round(float(score), 4),
                    })

            results.sort(key=lambda x: x["similarity_score"], reverse=True)
            _record_inference((time.perf_counter() - t0) * 1000.0, is_fallback=False)
            return results

        except Exception as e:
            logger.warning(f"[AI Bridge] Similarity check failed: {e}")
            _record_inference((time.perf_counter() - t0) * 1000.0, is_fallback=True)
            return []

    @staticmethod
    async def get_similar_complaints_async(
        new_text: str,
        existing_complaints: List[dict],
        threshold: float = 0.70,
    ) -> List[dict]:
        """Non-blocking wrapper — runs SBERT encoding in a thread pool."""
        return await asyncio.to_thread(
            AIBridge.get_similar_complaints, new_text, existing_complaints, threshold
        )

    @staticmethod
    def classify_complaint(text: str) -> Dict[str, Any]:
        """Classify complaint using DistilBERT with keyword-rule fallback."""
        if not text:
            return {"category": "General", "confidence": 0, "source": "rules", "is_fallback": True}

        t0 = time.perf_counter()
        if distilbert_classifier is not None:
            try:
                res = distilbert_classifier.classify(text)
                latency_ms = (time.perf_counter() - t0) * 1000.0
                _record_inference(latency_ms, is_fallback=bool(res.get("is_fallback", False)))
                return res
            except Exception as e:
                logger.warning(f"[AI Bridge] DistilBERT classification failed ({e}) — falling back to rules")

        category, confidence = fallback_classify(text)
        _record_inference((time.perf_counter() - t0) * 1000.0, is_fallback=True)
        return {
            "category": category,
            "confidence": confidence,
            "source": "rules",
            "model_name": "rule-based",
            "is_fallback": True,
        }

    @staticmethod
    async def classify_complaint_async(text: str) -> Dict[str, Any]:
        """Non-blocking DistilBERT classification wrapper."""
        return await asyncio.to_thread(AIBridge.classify_complaint, text)

    @staticmethod
    def analyze_image(image_path: str, category: str = "General") -> Dict[str, Any]:
        """Run YOLOv8 object detection, relevance scoring, and visual severity estimation."""
        if yolo_validator is None or not image_path:
            return {
                "status": "unavailable",
                "detections": [],
                "object_count": 0,
                "detected_classes": [],
                "confidence_avg": 0.0,
                "quality_flag": "analysis_unavailable",
                "is_fallback": True,
            }

        t0 = time.perf_counter()
        detection = yolo_validator.analyze_image(image_path)
        latency_ms = (time.perf_counter() - t0) * 1000.0
        is_fallback = detection.get("status") != "success"
        _record_inference(latency_ms, is_fallback=is_fallback)

        relevance = yolo_validator.score_relevance(detection.get("detections", []), category)
        visual_severity = yolo_validator.estimate_visual_severity(detection.get("detections", []))
        return {
            **detection,
            "relevance": relevance,
            "visual_severity": visual_severity,
            "latency_ms": round(latency_ms, 1),
            "is_fallback": is_fallback,
        }

    @staticmethod
    async def analyze_image_async(image_path: str, category: str = "General") -> Dict[str, Any]:
        """Non-blocking YOLOv8 image analysis wrapper."""
        return await asyncio.to_thread(AIBridge.analyze_image, image_path, category)

    @staticmethod
    def warmup_models_sync(load_missing: bool = True) -> Dict[str, bool]:
        """Ensure DistilBERT, SBERT, and YOLOv8 models are loaded into memory."""
        with _telemetry_lock:
            _telemetry["warming_up"] = True

        distilbert_ok = False
        sbert_ok = False
        yolo_ok = False
        try:
            if _distilbert_mod is not None:
                distilbert_ok = _distilbert_mod._load_pipeline() is not None if load_missing else (_distilbert_mod._MODEL_AVAILABLE is True)
            if SBERT_AVAILABLE:
                sbert_ok = _get_sbert_model() is not None if load_missing else (sbert_model is not None)
            if _yolo_mod is not None:
                yolo_ok = _yolo_mod._load_model() is not None if load_missing else (_yolo_mod._MODEL_AVAILABLE is True)
        finally:
            with _telemetry_lock:
                _telemetry["warming_up"] = False

        AIBridge.sbert_available = bool(sbert_ok)
        return {
            "distilbert": bool(distilbert_ok),
            "sbert": bool(sbert_ok),
            "yolo": bool(yolo_ok),
        }

    @staticmethod
    async def warmup_models_async(load_missing: bool = True) -> Dict[str, bool]:
        """Warm up ML models off the event loop."""
        return await asyncio.to_thread(AIBridge.warmup_models_sync, load_missing)

    @staticmethod
    def get_health_snapshot(
        persisted_inferences: int = 0,
        classifier_ok: Optional[bool] = None,
    ) -> Dict[str, Any]:
        """Return unified model health & telemetry compatible with Admin UI and legacy consumers."""
        distilbert_ok = bool(_distilbert_mod is not None and _distilbert_mod._MODEL_AVAILABLE is True)
        sbert_ok = bool(SBERT_AVAILABLE and sbert_model is not None)
        yolo_ok = bool(_yolo_mod is not None and _yolo_mod._MODEL_AVAILABLE is True)

        if classifier_ok is None:
            classifier_ok = distilbert_ok or True  # rule-based fallback keeps classification available

        with _telemetry_lock:
            live_calls = int(_telemetry["total_inferences"])
            fallback_calls = int(_telemetry["fallback_inferences"])
            total_latency = float(_telemetry["total_latency_ms"])
            warming_up = bool(_telemetry["warming_up"])

        total_inferences = int(persisted_inferences) + live_calls
        avg_latency_ms = round(total_latency / live_calls, 1) if live_calls > 0 else 0
        fallback_rate = round(fallback_calls / live_calls, 4) if live_calls > 0 else 0.0

        all_ml_ready = distilbert_ok and sbert_ok and yolo_ok
        return {
            "status": "operational" if classifier_ok else "degraded",
            "classifier": "healthy" if classifier_ok else "degraded",
            "classifier_type": "distilbert_zero_shot" if distilbert_ok else "rule_based_keywords",
            "priority_engine": "healthy",
            "distilbert": distilbert_ok,
            "sbert": sbert_ok,
            "yolo": yolo_ok,
            "models": {
                "distilbert": distilbert_ok,
                "sbert": sbert_ok,
                "yolo": yolo_ok,
            },
            "total_inferences": total_inferences,
            "avg_latency_ms": avg_latency_ms,
            "fallback_rate": fallback_rate,
            "warming_up": warming_up,
            "components": {
                "classifier": distilbert_ok,
                "text_classifier": "operational (DistilBERT)" if distilbert_ok else "operational (rule-based fallback)",
                "sbert_similarity": "operational" if sbert_ok else "unavailable (fallback: word-overlap)",
                "yolo_vision": "operational" if yolo_ok else "unavailable",
                "priority_scoring_engine": "operational (rule-based)",
                "spatial_clustering": "operational",
            },
            "overall": "healthy" if all_ml_ready else ("partial" if classifier_ok else "degraded"),
            "note": (
                "All ML models active (DistilBERT, SBERT, YOLOv8)."
                if all_ml_ready
                else "One or more ML models are loading or using rule-based/lexical fallback."
            ),
        }

    @staticmethod
    def get_urgency_severity(text: str) -> Dict[str, Any]:
        """Detect urgency and severity levels (rule-based)."""
        if not text:
            return {"urgency": "Low", "severity": "Low"}

        score = get_urgency_score(text)

        if score >= 7:
            urgency = "High"
        elif score >= 4:
            urgency = "Medium"
        else:
            urgency = "Low"

        return {
            "urgency": urgency,
            "severity": urgency,
            "urgency_score": score,
            "source": "rules",
        }

    @staticmethod
    def get_complaint_patterns(complaints_data: List[dict]) -> List[dict]:
        """Get AI-generated insights about recurring patterns using clustering."""
        if not complaints_data or len(complaints_data) < 2:
            return []

        wrapped_complaints = [
            ComplaintWrapper(
                id=c.get("id"),
                description=c.get("text", ""),
                category=c.get("category", ""),
                ward=c.get("ward", ""),
            )
            for c in complaints_data
        ]

        clusters = cluster_complaints_by_text(wrapped_complaints)

        insights = []
        for cluster in clusters:
            if cluster["count"] < 2:
                continue
            insights.append({
                "insight_name": f"Recurring {cluster['category']} Issue",
                "category": cluster["category"],
                "support_count": cluster["count"],
                "locations": [cluster["ward"]] if cluster["ward"] else [],
                "complaint_ids": cluster["member_ids"],
                "top_keywords": [],
            })

        return insights

    @staticmethod
    def check_Duplicates(
        new_text: str,
        existing_complaints: List[dict],
        threshold: float = 0.60,
    ) -> Dict[str, Any]:
        """Check if new_text is semantically or lexically duplicate of existing complaints."""
        matches = AIBridge.get_similar_complaints(new_text, existing_complaints, threshold=threshold)
        if matches:
            return {
                "is_duplicate": True,
                "confidence": matches[0].get("similarity_score", 0.0),
                "matched_id": matches[0].get("complaint_id"),
                "matches": matches,
            }
        # Fallback word-overlap matching if SBERT model is not loaded or returns empty
        if new_text and existing_complaints:
            new_words = {w.lower() for w in new_text.split() if len(w) > 3}
            for c in existing_complaints:
                other_text = c.get("text", "")
                other_words = {w.lower() for w in other_text.split() if len(w) > 3}
                if new_words and other_words:
                    intersection = new_words.intersection(other_words)
                    union = new_words.union(other_words)
                    score = len(intersection) / len(union) if union else 0.0
                    if score >= 0.35:
                        return {
                            "is_duplicate": True,
                            "confidence": round(float(score), 3),
                            "matched_id": c.get("id"),
                            "matches": [{"complaint_id": c.get("id"), "similarity_score": round(float(score), 3)}],
                        }
        return {"is_duplicate": False, "confidence": 0.0, "matches": []}


# Singleton instance
ai_bridge = AIBridge()


def get_ai_bridge() -> AIBridge:
    """Return the canonical AIBridge singleton instance."""
    return ai_bridge


def format_yolo_media_entry(yolo_res: Dict[str, Any]) -> Dict[str, Any]:
    """Normalize raw YOLOv8 bridge output into a compact serializable dict."""
    return {
        "yolo_labels": yolo_res.get("detected_classes", []),
        "detections": yolo_res.get("detections", []),
        "object_count": yolo_res.get("object_count", 0),
        "confidence": yolo_res.get("confidence_avg", 0.0),
        "quality_flag": yolo_res.get("quality_flag"),
        "relevance_score": (yolo_res.get("relevance") or {}).get("relevance_score", 0.0),
        "visual_severity": (yolo_res.get("visual_severity") or {}).get("severity_label", "Low"),
    }


async def upsert_yolo_media_analysis(
    session,
    complaint,
    media_id,
    yolo_res: Dict[str, Any],
) -> Optional[Dict[str, Any]]:
    """Persist YOLOv8 detections for a media attachment into AIAnalysisResult."""
    if not yolo_res or yolo_res.get("status") != "success":
        return None

    from sqlalchemy import select
    from ..models.orm.ai import AIAnalysisResult

    entry = format_yolo_media_entry(yolo_res)
    row = (
        await session.execute(
            select(AIAnalysisResult).where(AIAnalysisResult.complaint_id == complaint.id)
        )
    ).scalar_one_or_none()

    if row is None:
        row = AIAnalysisResult(
            complaint_id=complaint.id,
            predicted_category=complaint.category,
            category_confidence=float(complaint.ai_confidence or 0.0),
            detected_objects=entry["yolo_labels"],
            raw_model_outputs={"yolo_media": {str(media_id): entry}},
        )
        session.add(row)
    else:
        outputs = dict(row.raw_model_outputs or {})
        media_map = dict(outputs.get("yolo_media") or {})
        media_map[str(media_id)] = entry
        outputs["yolo_media"] = media_map
        row.detected_objects = sorted({
            lbl for item in media_map.values() for lbl in item.get("yolo_labels", [])
        })
        row.raw_model_outputs = outputs
    return entry
