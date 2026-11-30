'use client';

import { useState, useRef, useEffect, useCallback } from 'react';
import { Camera, RefreshCw, X, MapPin, ShieldCheck, AlertCircle, Loader2 } from 'lucide-react';
import { useLanguage } from '@/lib/i18n';

function drawRoundedRectPath(ctx, x, y, w, h, r) {
    const rad = Math.min(r, w / 2, h / 2);
    ctx.beginPath();
    ctx.moveTo(x + rad, y);
    ctx.lineTo(x + w - rad, y);
    ctx.quadraticCurveTo(x + w, y, x + w, y + rad);
    ctx.lineTo(x + w, y + h - rad);
    ctx.quadraticCurveTo(x + w, y + h, x + w - rad, y + h);
    ctx.lineTo(x + rad, y + h);
    ctx.quadraticCurveTo(x, y + h, x, y + h - rad);
    ctx.lineTo(x, y + rad);
    ctx.quadraticCurveTo(x, y, x + rad, y);
    ctx.closePath();
}

function wrapTextLines(ctx, text, maxWidth, maxLines) {
    const words = String(text || '').trim().split(/\s+/).filter(Boolean);
    if (words.length === 0) return [''];
    const lines = [];
    let current = '';

    for (let i = 0; i < words.length; i += 1) {
        const candidate = current ? `${current} ${words[i]}` : words[i];
        if (ctx.measureText(candidate).width <= maxWidth) {
            current = candidate;
        } else {
            if (current) lines.push(current);
            current = words[i];
            if (lines.length === maxLines - 1) {
                const rest = [current, ...words.slice(i + 1)].join(' ');
                let trimmed = rest;
                while (trimmed.length > 3 && ctx.measureText(`${trimmed}…`).width > maxWidth) {
                    trimmed = trimmed.slice(0, -1);
                }
                lines.push(trimmed === rest ? rest : `${trimmed}…`);
                return lines;
            }
        }
    }
    if (current) lines.push(current);
    return lines.slice(0, maxLines);
}

function latLngToTileInfo(lat, lng, zoom = 17) {
    const n = 2 ** zoom;
    const clampedLat = Math.max(-85, Math.min(85, lat));
    const latRad = (clampedLat * Math.PI) / 180;
    const exactX = ((lng + 180) / 360) * n;
    const exactY = ((1 - Math.log(Math.tan(latRad) + 1 / Math.cos(latRad)) / Math.PI) / 2) * n;
    const tileX = Math.max(0, Math.min(n - 1, Math.floor(exactX)));
    const tileY = Math.max(0, Math.min(n - 1, Math.floor(exactY)));
    return {
        zoom,
        tileX,
        tileY,
        fracX: exactX - tileX,
        fracY: exactY - tileY,
    };
}

function formatGpsCameraTimestamp() {
    const now = new Date();
    const dd = String(now.getDate()).padStart(2, '0');
    const mm = String(now.getMonth() + 1).padStart(2, '0');
    const yy = String(now.getFullYear()).slice(-2);
    const hours24 = now.getHours();
    const ampm = hours24 >= 12 ? 'PM' : 'AM';
    const hh = String(hours24 % 12 || 12).padStart(2, '0');
    const min = String(now.getMinutes()).padStart(2, '0');

    // getTimezoneOffset returns minutes behind UTC (e.g. -330 for IST +05:30)
    const offsetMin = -now.getTimezoneOffset();
    const sign = offsetMin >= 0 ? '+' : '-';
    const absMin = Math.abs(offsetMin);
    const tzH = String(Math.floor(absMin / 60)).padStart(2, '0');
    const tzM = String(absMin % 60).padStart(2, '0');
    return `${dd}/${mm}/${yy} ${hh}:${min} ${ampm} GMT ${sign}${tzH}:${tzM}`;
}

/**
 * GeotaggedCameraCapture — Direct in-app live camera capture with GPS Map Camera watermark burn-in.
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

    const loadImageWithTimeout = (src, timeoutMs = 2400) =>
        new Promise((resolve) => {
            let settled = false;
            const img = new window.Image();
            img.crossOrigin = 'anonymous';
            const timer = setTimeout(() => {
                if (!settled) {
                    settled = true;
                    resolve(null);
                }
            }, timeoutMs);
            img.onload = () => {
                if (!settled) {
                    settled = true;
                    clearTimeout(timer);
                    resolve(img);
                }
            };
            img.onerror = () => {
                if (!settled) {
                    settled = true;
                    clearTimeout(timer);
                    resolve(null);
                }
            };
            img.src = src;
        });

    const stampAndDeliver = useCallback(
        async (drawSource, width, height, activeCoords) => {
            const canvas = document.createElement('canvas');
            const maxDim = 1600;
            const scale = Math.min(1, maxDim / Math.max(width, height));
            canvas.width = Math.round(width * scale);
            canvas.height = Math.round(height * scale);

            const ctx = canvas.getContext('2d');
            ctx.drawImage(drawSource, 0, 0, canvas.width, canvas.height);

            const lat = activeCoords?.lat ?? null;
            const lng = activeCoords?.lng ?? null;
            const hasCoords = lat !== null && lng !== null;

            // Fetch satellite map tile & reverse-geocoded place in parallel (bounded 2.4s timeout)
            const googleKey = process.env.NEXT_PUBLIC_GOOGLE_MAPS_KEY;

            const mapPromise = (async () => {
                if (!hasCoords) return { img: null, source: 'fallback', tileInfo: null };
                if (googleKey) {
                    const gUrl =
                        `https://maps.googleapis.com/maps/api/staticmap` +
                        `?center=${lat},${lng}&zoom=17&size=240x240&maptype=satellite&key=${googleKey}`;
                    const img = await loadImageWithTimeout(gUrl, 2400);
                    if (img) return { img, source: 'google', tileInfo: null };
                }
                const info = latLngToTileInfo(lat, lng, 17);
                const esriUrl = `https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/${info.zoom}/${info.tileY}/${info.tileX}`;
                const esriImg = await loadImageWithTimeout(esriUrl, 2400);
                if (esriImg) return { img: esriImg, source: 'esri', tileInfo: info };
                return { img: null, source: 'fallback', tileInfo: null };
            })();

            const geoPromise = (async () => {
                if (!hasCoords) {
                    return {
                        cityLine: 'Location Pending',
                        addrLine: 'GPS coordinates unavailable',
                    };
                }
                const coordStr = `${lat.toFixed(6)}, ${lng.toFixed(6)}`;
                if (googleKey) {
                    try {
                        const ctrl = new AbortController();
                        const tm = setTimeout(() => ctrl.abort(), 2400);
                        const geoRes = await fetch(
                            `https://maps.googleapis.com/maps/api/geocode/json?latlng=${lat},${lng}&key=${googleKey}`,
                            { signal: ctrl.signal }
                        );
                        clearTimeout(tm);
                        const geoData = await geoRes.json();
                        if (geoData.status === 'OK' && geoData.results?.length > 0) {
                            const result = geoData.results[0];
                            const comps = result.address_components || [];
                            const getComp = (type) => comps.find((c) => c.types.includes(type))?.long_name || '';
                            const city = getComp('locality') || getComp('administrative_area_level_2');
                            const state = getComp('administrative_area_level_1');
                            const country = getComp('country');
                            const cityLine = [city, state, country].filter(Boolean).join(', ') || 'Location Verified';
                            return { cityLine, addrLine: result.formatted_address || coordStr };
                        }
                    } catch {
                        // Fall through to Nominatim
                    }
                }
                try {
                    const ctrl = new AbortController();
                    const tm = setTimeout(() => ctrl.abort(), 2400);
                    const nomRes = await fetch(
                        `https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=${lat}&lon=${lng}&accept-language=en`,
                        { signal: ctrl.signal }
                    );
                    clearTimeout(tm);
                    if (nomRes.ok) {
                        const data = await nomRes.json();
                        const a = data.address || {};
                        const city = a.city || a.town || a.village || a.suburb || a.city_district || a.state_district;
                        const state = a.state;
                        const country = a.country;
                        const cityLine = [city, state, country]
                            .filter((v, idx, arr) => v && arr.indexOf(v) === idx)
                            .join(', ') || 'GPS Location Verified';
                        return { cityLine, addrLine: data.display_name || coordStr };
                    }
                } catch {
                    // Offline or blocked — keep numeric coordinates fallback
                }
                return { cityLine: 'GPS Location Verified', addrLine: `Coordinates: ${coordStr}` };
            })();

            const [mapData, place] = await Promise.all([mapPromise, geoPromise]);

            // ── Layout matching GPS Map Camera reference image ────────────────────
            const shortSide = Math.min(canvas.width, canvas.height);
            const margin = Math.max(8, Math.round(shortSide * 0.016));
            const gap = Math.max(6, Math.round(shortSide * 0.012));
            const radius = Math.max(6, Math.round(shortSide * 0.014));

            const cityFontSize = Math.max(15, Math.min(34, Math.round(shortSide * 0.036)));
            const addrFontSize = Math.max(11, Math.min(23, Math.round(shortSide * 0.024)));
            const metaFontSize = Math.max(12, Math.min(24, Math.round(shortSide * 0.025)));
            const badgeFontSize = Math.max(11, Math.min(22, Math.round(shortSide * 0.025)));

            const mapW = Math.max(92, Math.min(260, Math.round(canvas.width * 0.21)));
            const cardX = margin + mapW + gap;
            const cardW = Math.max(140, canvas.width - cardX - margin);
            const cardPadX = Math.max(10, Math.round(cardW * 0.025));
            const cardPadY = Math.max(8, Math.round(shortSide * 0.016));
            const innerW = Math.max(60, cardW - cardPadX * 2);

            ctx.font = `400 ${addrFontSize}px system-ui, -apple-system, sans-serif`;
            const addrLines = wrapTextLines(ctx, place.addrLine, innerW, 2);

            const cityLineH = Math.round(cityFontSize * 1.25);
            const addrLineH = Math.round(addrFontSize * 1.25);
            const metaLineH = Math.round(metaFontSize * 1.25);
            const lineGap = Math.max(3, Math.round(shortSide * 0.005));

            const cardH =
                cardPadY * 2 +
                cityLineH +
                lineGap +
                addrLines.length * addrLineH +
                lineGap * 1.4 +
                metaLineH * 3 +
                lineGap * 2.2;

            const barTop = canvas.height - margin - cardH;

            // 1. Bottom-left mini satellite map thumbnail
            ctx.save();
            drawRoundedRectPath(ctx, margin, barTop, mapW, cardH, Math.max(4, radius * 0.6));
            ctx.clip();

            if (mapData.img) {
                ctx.drawImage(mapData.img, margin, barTop, mapW, cardH);
            } else {
                // Procedural satellite terrain fallback
                ctx.fillStyle = '#2a3630';
                ctx.fillRect(margin, barTop, mapW, cardH);
                ctx.fillStyle = '#424b44';
                ctx.fillRect(margin + mapW * 0.08, barTop + cardH * 0.08, mapW * 0.36, cardH * 0.34);
                ctx.fillRect(margin + mapW * 0.56, barTop + cardH * 0.12, mapW * 0.36, cardH * 0.36);
                ctx.fillRect(margin + mapW * 0.10, barTop + cardH * 0.56, mapW * 0.35, cardH * 0.32);
                ctx.fillStyle = '#224830';
                ctx.fillRect(margin + mapW * 0.54, barTop + cardH * 0.58, mapW * 0.38, cardH * 0.34);
                ctx.strokeStyle = '#70767e';
                ctx.lineWidth = Math.max(2, Math.round(mapW * 0.045));
                ctx.beginPath();
                ctx.moveTo(margin, barTop + cardH * 0.49);
                ctx.lineTo(margin + mapW, barTop + cardH * 0.52);
                ctx.moveTo(margin + mapW * 0.5, barTop);
                ctx.lineTo(margin + mapW * 0.49, barTop + cardH);
                ctx.stroke();
            }

            // Red Google-Maps-style pin centered in the mini-map
            const pinX = margin + mapW / 2;
            const pinY = barTop + cardH / 2;
            const pinR = Math.max(6, Math.min(14, Math.round(Math.min(mapW, cardH) * 0.12)));

            ctx.fillStyle = 'rgba(0, 0, 0, 0.45)';
            ctx.beginPath();
            ctx.ellipse(pinX, pinY + pinR * 1.35, pinR * 0.65, pinR * 0.25, 0, 0, Math.PI * 2);
            ctx.fill();

            const headY = pinY - pinR * 0.35;
            ctx.fillStyle = '#E53935';
            ctx.beginPath();
            ctx.arc(pinX, headY, pinR, 0, Math.PI * 2);
            ctx.fill();
            ctx.beginPath();
            ctx.moveTo(pinX - pinR * 0.85, headY + pinR * 0.45);
            ctx.lineTo(pinX, pinY + pinR * 1.3);
            ctx.lineTo(pinX + pinR * 0.85, headY + pinR * 0.45);
            ctx.closePath();
            ctx.fill();

            ctx.fillStyle = '#781414';
            ctx.beginPath();
            ctx.arc(pinX, headY, pinR * 0.36, 0, Math.PI * 2);
            ctx.fill();

            // Subtle attribution badge in bottom-left of mini-map
            const attrSize = Math.max(9, Math.min(15, Math.round(cardH * 0.12)));
            ctx.font = `700 ${attrSize}px system-ui, -apple-system, sans-serif`;
            ctx.fillStyle = 'rgba(0,0,0,0.65)';
            ctx.fillText(mapData.source === 'google' ? 'Google' : mapData.source === 'esri' ? 'Satellite' : 'GPS Map', margin + 6, barTop + cardH - 5);
            ctx.fillStyle = '#FFFFFF';
            ctx.fillText(mapData.source === 'google' ? 'Google' : mapData.source === 'esri' ? 'Satellite' : 'GPS Map', margin + 5, barTop + cardH - 6);
            ctx.restore();

            ctx.strokeStyle = 'rgba(255, 255, 255, 0.72)';
            ctx.lineWidth = 1.5;
            drawRoundedRectPath(ctx, margin, barTop, mapW, cardH, Math.max(4, radius * 0.6));
            ctx.stroke();

            // 2. Dark translucent info card to the right of mini-map
            ctx.fillStyle = 'rgba(16, 18, 22, 0.72)';
            drawRoundedRectPath(ctx, cardX, barTop, cardW, cardH, radius);
            ctx.fill();

            ctx.strokeStyle = 'rgba(255, 255, 255, 0.24)';
            ctx.lineWidth = 1.2;
            drawRoundedRectPath(ctx, cardX, barTop, cardW, cardH, radius);
            ctx.stroke();

            ctx.textBaseline = 'top';
            let curY = barTop + cardPadY;

            // Line 1: City, State, Country
            ctx.fillStyle = '#FFFFFF';
            ctx.font = `700 ${cityFontSize}px system-ui, -apple-system, sans-serif`;
            let cityDisplay = place.cityLine;
            while (cityDisplay.length > 4 && ctx.measureText(cityDisplay).width > innerW) {
                cityDisplay = `${cityDisplay.slice(0, -4)}…`;
            }
            ctx.fillText(cityDisplay, cardX + cardPadX, curY);
            curY += cityLineH + lineGap;

            // Line 2: Full formatted address (1-2 lines)
            ctx.fillStyle = '#F2F4F8';
            ctx.font = `400 ${addrFontSize}px system-ui, -apple-system, sans-serif`;
            for (const line of addrLines) {
                ctx.fillText(line, cardX + cardPadX, curY);
                curY += addrLineH;
            }
            curY += lineGap * 1.4;

            // Lines 3-5: Lat, Long, Timestamp
            const accSuffix = activeCoords?.accuracy ? ` (±${Math.round(activeCoords.accuracy)}m)` : '';
            ctx.fillStyle = '#FFFFFF';
            ctx.font = `400 ${metaFontSize}px system-ui, -apple-system, sans-serif`;
            ctx.fillText(hasCoords ? `Lat ${lat.toFixed(6)}°` : 'Lat Unavailable', cardX + cardPadX, curY);
            curY += metaLineH + lineGap;

            ctx.fillText(hasCoords ? `Long ${lng.toFixed(6)}°${accSuffix}` : 'Long Unavailable', cardX + cardPadX, curY);
            curY += metaLineH + lineGap;

            ctx.fillStyle = '#E5E7EB';
            ctx.fillText(formatGpsCameraTimestamp(), cardX + cardPadX, curY);

            // 3. Top-right "GPS Map Camera" pill badge above the dark card
            const brandText = 'GPS Map Camera';
            ctx.font = `700 ${badgeFontSize}px system-ui, -apple-system, sans-serif`;
            const brandW = ctx.measureText(brandText).width;
            const iconSize = Math.round(badgeFontSize * 1.15);
            const pillPadX = Math.round(badgeFontSize * 0.65);
            const pillPadY = Math.round(badgeFontSize * 0.32);
            const iconGap = Math.round(badgeFontSize * 0.45);
            const pillW = pillPadX * 2 + iconSize + iconGap + brandW;
            const pillH = pillPadY * 2 + Math.round(badgeFontSize * 1.15);
            const pillGap = Math.max(5, Math.round(shortSide * 0.01));
            const pillX = canvas.width - margin - pillW;
            const pillY = barTop - pillGap - pillH;

            ctx.fillStyle = 'rgba(16, 18, 24, 0.74)';
            drawRoundedRectPath(ctx, pillX, pillY, pillW, pillH, Math.max(5, radius * 0.7));
            ctx.fill();

            // Blue-gold camera badge icon inside pill
            const ix = pillX + pillPadX;
            const iy = pillY + (pillH - iconSize) / 2;
            ctx.fillStyle = '#2563EB';
            drawRoundedRectPath(ctx, ix, iy, iconSize, iconSize, Math.round(iconSize * 0.22));
            ctx.fill();
            ctx.fillStyle = '#FACC15';
            ctx.beginPath();
            ctx.arc(ix + iconSize / 2, iy + iconSize / 2, iconSize * 0.30, 0, Math.PI * 2);
            ctx.fill();
            ctx.fillStyle = '#0F172A';
            ctx.beginPath();
            ctx.arc(ix + iconSize / 2, iy + iconSize / 2, iconSize * 0.16, 0, Math.PI * 2);
            ctx.fill();

            ctx.fillStyle = '#FFFFFF';
            ctx.textBaseline = 'middle';
            ctx.fillText(brandText, ix + iconSize + iconGap, pillY + pillH / 2 + 0.5);

            // ── Produce JPEG output ───────────────────────────────────────────────
            const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/jpeg', 0.88));
            if (!blob) return;

            const fileName = `samadhan_geotag_${Date.now()}.jpg`;
            const file = new File([blob], fileName, { type: 'image/jpeg' });
            const url = URL.createObjectURL(blob);

            onCapture({
                url,
                file,
                geotag:
                    hasCoords
                        ? { lat, lng, accuracy: activeCoords.accuracy ?? null }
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
                            <div className="absolute bottom-3 left-3 right-3 rounded-lg bg-black/75 border border-white/25 px-3 py-2 flex items-center justify-between gap-2 text-[11px] text-white">
                                <span className="inline-flex items-center gap-1.5 font-mono tabular-nums truncate">
                                    <MapPin size={13} style={{ color: '#FF9442' }} className="shrink-0" />
                                    {coordinates?.lat != null && coordinates?.lng != null
                                        ? `GPS ${coordinates.lat.toFixed(5)}, ${coordinates.lng.toFixed(5)}`
                                        : t('gps_manual_fallback_short')}
                                </span>
                                <span className="text-[10px] font-semibold shrink-0" style={{ color: '#34D399' }}>
                                    GPS Map Camera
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
