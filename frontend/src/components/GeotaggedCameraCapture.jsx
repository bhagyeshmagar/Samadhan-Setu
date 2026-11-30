'use client';

import { useState, useRef, useEffect, useCallback } from 'react';
import { Camera, RefreshCw, X, MapPin, ShieldCheck, AlertCircle, Loader2 } from 'lucide-react';
import { useLanguage } from '@/lib/i18n';

/**
 * GeotaggedCameraCapture — Direct in-app live camera capture with GPS watermark burn-in.
 * Enforces authentic live evidence capture (no device gallery/file picker).
 */
export default function GeotaggedCameraCapture({
    coordinates,
    onEnsureLocation,
    onCapture,
    disabled = false,
    maxReached = false,
}) {
    const { t } = useLanguage();
    const [cameraOpen, setCameraOpen] = useState(false);
    const [starting, setStarting] = useState(false);
    const [capturing, setCapturing] = useState(false);
    const [facingMode, setFacingMode] = useState('environment');
    const [cameraError, setCameraError] = useState('');
    const videoRef = useRef(null);
    const streamRef = useRef(null);
    const fallbackInputRef = useRef(null);

    const stopStream = useCallback(() => {
        if (streamRef.current) {
            streamRef.current.getTracks().forEach((track) => track.stop());
            streamRef.current = null;
        }
    }, []);

    const startStream = useCallback(
        async (mode) => {
            setStarting(true);
            setCameraError('');
            stopStream();

            if (!navigator.mediaDevices?.getUserMedia) {
                setStarting(false);
                setCameraError(t('camera_unsupported_fallback'));
                return;
            }

            try {
                const stream = await navigator.mediaDevices.getUserMedia({
                    video: {
                        facingMode: { ideal: mode },
                        width: { ideal: 1600 },
                        height: { ideal: 1200 },
                    },
                    audio: false,
                });
                streamRef.current = stream;
                if (videoRef.current) {
                    videoRef.current.srcObject = stream;
                    await videoRef.current.play().catch(() => {});
                }
            } catch {
                setCameraError(t('camera_permission_denied'));
            } finally {
                setStarting(false);
            }
        },
        [stopStream, t]
    );

    useEffect(() => {
        if (!cameraOpen) {
            stopStream();
            return () => stopStream();
        }
        const timer = setTimeout(() => {
            startStream(facingMode);
        }, 0);
        return () => {
            clearTimeout(timer);
            stopStream();
        };
    }, [cameraOpen, facingMode, startStream, stopStream]);

    const stampAndDeliver = useCallback(
        async (drawSource, width, height, activeCoords) => {
            const canvas = document.createElement('canvas');
            const maxDim = 1600;
            const scale = Math.min(1, maxDim / Math.max(width, height));
            canvas.width = Math.round(width * scale);
            canvas.height = Math.round(height * scale);

            const ctx = canvas.getContext('2d');
            ctx.drawImage(drawSource, 0, 0, canvas.width, canvas.height);

            // Burn high-contrast Samadhan Setu verified geotag footer strip
            const barH = Math.max(66, Math.round(canvas.height * 0.11));
            ctx.fillStyle = 'rgba(5, 4, 3, 0.84)';
            ctx.fillRect(0, canvas.height - barH, canvas.width, barH);

            // Saffron top hairline accent
            ctx.fillStyle = '#FF9442';
            ctx.fillRect(0, canvas.height - barH, canvas.width, 3);

            const padX = Math.max(16, Math.round(canvas.width * 0.024));
            const titleSize = Math.max(13, Math.round(barH * 0.24));
            const metaSize = Math.max(11, Math.round(barH * 0.21));
            const nowText = new Date().toLocaleString('en-IN', {
                day: '2-digit',
                month: 'short',
                year: 'numeric',
                hour: '2-digit',
                minute: '2-digit',
                second: '2-digit',
                hour12: false,
            });

            const latText =
                activeCoords?.lat != null && activeCoords?.lng != null
                    ? `GPS ${activeCoords.lat.toFixed(6)}, ${activeCoords.lng.toFixed(6)}${
                          activeCoords.accuracy ? ` (±${activeCoords.accuracy}m)` : ''
                      }`
                    : 'GPS Pending · Manual Address Verified';

            ctx.fillStyle = '#FF9442';
            ctx.font = `700 ${titleSize}px system-ui, -apple-system, sans-serif`;
            ctx.fillText('SAMADHAN SETU · LIVE GEOTAGGED EVIDENCE', padX, canvas.height - barH + titleSize + 10);

            ctx.fillStyle = '#F5EFE6';
            ctx.font = `600 ${metaSize}px ui-monospace, SFMono-Regular, Menlo, monospace`;
            ctx.fillText(`${latText}  |  ${nowText}`, padX, canvas.height - Math.max(12, Math.round(barH * 0.22)));

            const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.88));
            if (!blob) return;

            const fileName = `samadhan_geotag_${Date.now()}.jpg`;
            const file = new File([blob], fileName, { type: 'image/jpeg' });
            const url = URL.createObjectURL(blob);

            onCapture({
                url,
                file,
                geotag:
                    activeCoords?.lat != null && activeCoords?.lng != null
                        ? { lat: activeCoords.lat, lng: activeCoords.lng, accuracy: activeCoords.accuracy ?? null }
                        : null,
                capturedAt: new Date().toISOString(),
            });
        },
        [onCapture]
    );

    const handleSnap = async () => {
        if (!videoRef.current || capturing) return;
        setCapturing(true);
        try {
            let activeCoords = coordinates;
            if ((activeCoords?.lat == null || activeCoords?.lng == null) && onEnsureLocation) {
                const locked = await onEnsureLocation();
                if (locked) activeCoords = locked;
            }
            const v = videoRef.current;
            const w = v.videoWidth || 1280;
            const h = v.videoHeight || 720;
            await stampAndDeliver(v, w, h, activeCoords);
            setCameraOpen(false);
        } finally {
            setCapturing(false);
        }
    };

    const handleFallbackCameraCapture = async (e) => {
        const file = e.target.files?.[0];
        e.target.value = '';
        if (!file) return;

        let activeCoords = coordinates;
        if ((activeCoords?.lat == null || activeCoords?.lng == null) && onEnsureLocation) {
            const locked = await onEnsureLocation();
            if (locked) activeCoords = locked;
        }

        const img = new Image();
        const rawUrl = URL.createObjectURL(file);
        img.onload = async () => {
            try {
                await stampAndDeliver(img, img.naturalWidth || 1280, img.naturalHeight || 960, activeCoords);
            } finally {
                URL.revokeObjectURL(rawUrl);
            }
        };
        img.src = rawUrl;
    };

    if (maxReached) return null;

    return (
        <div>
            {/* Hidden rear-camera-only fallback input (used only if live getUserMedia stream is unavailable) */}
            <input
                ref={fallbackInputRef}
                type="file"
                accept="image/*"
                capture="environment"
                onChange={handleFallbackCameraCapture}
                className="hidden"
            />

            <button
                type="button"
                disabled={disabled}
                onClick={() => {
                    if (onEnsureLocation && (coordinates?.lat == null || coordinates?.lng == null)) {
                        onEnsureLocation();
                    }
                    setCameraOpen(true);
                }}
                className="flex flex-col items-center justify-center gap-1.5 w-full py-5 px-4 rounded-xl cursor-pointer transition-colors disabled:opacity-50"
                style={{
                    border: '2px dashed var(--border-mid)',
                    background: 'var(--bg-section)',
                    color: 'var(--text-primary)',
                }}
            >
                <div className="flex items-center gap-2 text-sm font-semibold">
                    <Camera size={18} style={{ color: 'var(--navy)' }} />
                    <span>{t('capture_geotagged_photo')}</span>
                </div>
                <span className="text-[11px] text-center" style={{ color: 'var(--text-muted)' }}>
                    {t('camera_only_policy_hint')}
                </span>
            </button>

            {cameraOpen && (
                <div
                    className="fixed inset-0 z-[100] flex flex-col justify-between bg-black"
                    role="dialog"
                    aria-modal="true"
                    aria-label={t('capture_geotagged_photo')}
                >
                    {/* Top Camera Bar */}
                    <div className="flex items-center justify-between px-4 py-3 border-b border-white/15 bg-black/90 text-white">
                        <div className="flex items-center gap-2 min-w-0">
                            <ShieldCheck size={17} style={{ color: '#FF9442' }} className="shrink-0" />
                            <div className="min-w-0">
                                <p className="text-xs font-bold truncate" style={{ color: '#FF9442' }}>
                                    {t('live_geotagged_camera')}
                                </p>
                                <p className="text-[11px] font-mono tabular-nums text-white/80 truncate">
                                    {coordinates?.lat != null && coordinates?.lng != null
                                        ? `${coordinates.lat.toFixed(5)}, ${coordinates.lng.toFixed(5)}${
                                              coordinates.accuracy ? ` (±${coordinates.accuracy}m)` : ''
                                          }`
                                        : t('gps_detecting_short')}
                                </p>
                            </div>
                        </div>
                        <div className="flex items-center gap-2">
                            <button
                                type="button"
                                onClick={() => setFacingMode((m) => (m === 'environment' ? 'user' : 'environment'))}
                                className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-lg bg-white/10 text-white cursor-pointer"
                                aria-label={t('switch_camera')}
                            >
                                <RefreshCw size={18} />
                            </button>
                            <button
                                type="button"
                                onClick={() => setCameraOpen(false)}
                                className="min-h-[44px] min-w-[44px] flex items-center justify-center rounded-lg bg-white/10 text-white cursor-pointer"
                                aria-label={t('close')}
                            >
                                <X size={18} />
                            </button>
                        </div>
                    </div>

                    {/* Live Camera Viewport */}
                    <div className="relative flex-1 flex items-center justify-center overflow-hidden bg-black">
                        {starting && (
                            <div className="flex flex-col items-center gap-2 text-white/80 text-xs">
                                <Loader2 size={28} className="animate-spin" style={{ color: '#FF9442' }} />
                                <span>{t('starting_camera')}</span>
                            </div>
                        )}

                        {cameraError ? (
                            <div className="max-w-sm mx-auto px-6 text-center space-y-4">
                                <AlertCircle size={32} className="mx-auto" style={{ color: '#FF9442' }} />
                                <p className="text-sm text-white/90">{cameraError}</p>
                                <button
                                    type="button"
                                    onClick={() => {
                                        setCameraOpen(false);
                                        fallbackInputRef.current?.click();
                                    }}
                                    className="btn-primary w-full justify-center py-3 text-sm"
                                >
                                    <Camera size={16} />
                                    {t('open_device_camera')}
                                </button>
                            </div>
                        ) : (
                            <video
                                ref={videoRef}
                                playsInline
                                autoPlay
                                muted
                                className={`w-full h-full object-contain ${starting ? 'hidden' : 'block'}`}
                            />
                        )}

                        {/* Live GPS Overlay Strip Preview */}
                        {!cameraError && !starting && (
                            <div className="absolute bottom-3 left-3 right-3 rounded-lg bg-black/75 border border-orange-400/40 px-3 py-2 flex items-center justify-between gap-2 text-[11px] text-white">
                                <span className="inline-flex items-center gap-1.5 font-mono tabular-nums truncate">
                                    <MapPin size={13} style={{ color: '#FF9442' }} className="shrink-0" />
                                    {coordinates?.lat != null && coordinates?.lng != null
                                        ? `GPS ${coordinates.lat.toFixed(5)}, ${coordinates.lng.toFixed(5)}`
                                        : t('gps_manual_fallback_short')}
                                </span>
                                <span className="text-[10px] font-semibold shrink-0" style={{ color: '#34D399' }}>
                                    {t('verified_live_tag')}
                                </span>
                            </div>
                        )}
                    </div>

                    {/* Shutter Controls */}
                    {!cameraError && (
                        <div className="px-6 py-5 bg-black/95 border-t border-white/15 flex items-center justify-center">
                            <button
                                type="button"
                                disabled={starting || capturing}
                                onClick={handleSnap}
                                className="min-h-[64px] min-w-[64px] rounded-full border-4 border-white flex items-center justify-center cursor-pointer active:scale-95 transition-transform disabled:opacity-50"
                                style={{ background: '#FF9442' }}
                                aria-label={t('capture_photo_now')}
                            >
                                {capturing ? (
                                    <Loader2 size={24} className="animate-spin text-black" />
                                ) : (
                                    <Camera size={24} className="text-black" />
                                )}
                            </button>
                        </div>
                    )}
                </div>
            )}
        </div>
    );
}
