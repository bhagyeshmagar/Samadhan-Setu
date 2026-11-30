"""
AI Bridge Service - Phase 1

Connects the backend to the AI services.
Single point of integration between backend and AI modules.
"""

import asyncio
import logging
from typing import List, Dict, Any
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

        try:
            model = _get_sbert_model()
            if model is None:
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
            return results

        except Exception as e:
            logger.warning(f"[AI Bridge] Similarity check failed: {e}")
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
        """Classify complaint using rule-based classification."""
        if not text:
            return {"category": "General", "confidence": 0}

        category, confidence = fallback_classify(text)
        return {"category": category, "confidence": confidence, "source": "rules"}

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
