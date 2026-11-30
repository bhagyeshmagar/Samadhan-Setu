'use client';

import { useState, useEffect, useCallback, useRef } from 'react';
import { useRouter } from 'next/navigation';
import Link from 'next/link';
import { useAuth } from '@/lib/auth';
import { useLanguage } from '@/lib/i18n';
import { complaintsAPI } from '@/lib/api';
import { useAIServices } from '@/hooks/useAIServices';
import { useGeolocation } from '@/hooks/useGeolocation';
import GeotaggedCameraCapture from '@/components/GeotaggedCameraCapture';
import {
    MapPin, CheckCircle, Loader2, Navigation,
    X, AlertCircle, AlertTriangle,
    ExternalLink, ShieldCheck, Activity, ChevronRight, RefreshCw
} from 'lucide-react';

export default function LodgeGrievance() {
    const { user, loading: authLoading, logout } = useAuth();
    const { t, tCategory, tPriority } = useLanguage();
    const router = useRouter();

    const [title, setTitle]           = useState('');
    const [description, setDescription] = useState('');
    const [location, setLocation]     = useState('');
    const [ward, setWard]             = useState('');
    const [images, setImages]         = useState([]);
    const [isPublic, setIsPublic]     = useState(true);

    const locationEditedRef = useRef(false);
    const wardEditedRef = useRef(false);

    const {
        coordinates,
        hasCoordinates,
        permissionState,
        status: geoStatus,
        loading: locationLoading,
        requestLocation,
        clearLocation,
    } = useGeolocation({
        autoRequest: true,
        onLocationResolved: useCallback((coords, geo) => {
            if (!locationEditedRef.current) {
                if (geo?.address) {
                    setLocation(geo.address);
                } else {
                    setLocation(`GPS: ${coords.lat.toFixed(6)}, ${coords.lng.toFixed(6)}`);
                }
            }
            if (!wardEditedRef.current && geo?.ward) {
                setWard(geo.ward);
            }
        }, []),
    });

    const {
        classify, classification, loading: aiLoading,
        checkSimilar, similarComplaints, clearSimilar
    } = useAIServices();

    const [loading, setLoading]               = useState(false);
    const [similarityLoading, setSimilarityLoading] = useState(false);
    const [error, setError]                   = useState('');
    const [success, setSuccess]               = useState(false);

    useEffect(() => {
        if (!authLoading && !user) router.push('/login');
    }, [user, authLoading, router]);

    // AI classification + similarity — debounced 1s
    useEffect(() => {
        const timer = setTimeout(async () => {
            if (description.length >= 15) {
                classify(description);
                setSimilarityLoading(true);
                try { await checkSimilar(description); }
                catch { /* silent */ }
                finally { setSimilarityLoading(false); }
            } else {
                clearSimilar();
            }
        }, 1000);
        return () => clearTimeout(timer);
    }, [description, classify, checkSimilar, clearSimilar]);

    const handleManualLocate = useCallback(async () => {
        setError('');
        locationEditedRef.current = false;
        const locked = await requestLocation({ timeoutMs: 8000, enableHighAccuracy: true, resolveAddress: true });
        if (!locked) {
            setError(t('err_location_denied'));
        }
    }, [requestLocation, t]);

    const handleCameraCapture = useCallback((capturedItem) => {
        setError('');
        setImages((prev) => {
            if (prev.length >= 3) return prev;
            return [...prev, capturedItem];
        });
    }, []);

    const removeImage = (idx) => {
        setImages((prev) => {
            const target = prev[idx];
            if (target?.url?.startsWith('blob:')) {
                URL.revokeObjectURL(target.url);
            }
            return prev.filter((_, i) => i !== idx);
        });
    };

    const handleSubmit = async (e) => {
        e.preventDefault();
        if (!title || !description || !location) {
            setError(t('err_required_fields'));
            return;
        }
        setLoading(true);
        setError('');
        try {
            // Automatic geolocation lock before submission unless user explicitly cleared or denied permission
            let finalLat = coordinates?.lat ?? null;
            let finalLng = coordinates?.lng ?? null;

            if ((finalLat == null || finalLng == null) && geoStatus !== 'cleared' && permissionState !== 'denied') {
                const autoCoords = await requestLocation({
                    timeoutMs: 4500,
                    enableHighAccuracy: true,
                    resolveAddress: false,
                });
                if (autoCoords) {
                    finalLat = autoCoords.lat;
                    finalLng = autoCoords.lng;
                }
            }

            const result = await complaintsAPI.submit({
                title,
                description,
                location,
                latitude: finalLat,
                longitude: finalLng,
                ward,
                is_public: isPublic,
            });
            if (images.length > 0 && result.id) {
                try {
                    await complaintsAPI.uploadImages(result.id, images.map((i) => i.file));
                } catch (imgErr) {
                    setError(`${t('grievance_registered')} (${imgErr.message})`);
                    setLoading(false);
                    return;
                }
            }
            setSuccess(true);
            setTimeout(() => router.push('/citizen/track'), 2000);
        } catch (err) {
            const msg = err.message || 'Submission failed';
            if (msg.includes('credentials') || msg.includes('401')) {
                logout();
                router.push('/login?expired=true');
            } else {
                setError(msg);
            }
        } finally {
            setLoading(false);
        }
    };

    if (authLoading) {
        return (
            <div className="flex h-[60vh] items-center justify-center">
                <Loader2 className="animate-spin" size={32} style={{ color: 'var(--navy)' }} />
            </div>
        );
    }

    /* ── Success screen ── */
    if (success) {
        return (
            <div className="max-w-md mx-auto mt-20">
                <div className="gov-card p-12 text-center"
                    style={{ borderTop: '4px solid var(--india-green)' }}>
                    <div className="w-16 h-16 rounded-full flex items-center justify-center mx-auto mb-5"
                        style={{ background: 'var(--india-green-light)' }}>
                        <CheckCircle size={36} style={{ color: 'var(--india-green)' }} />
                    </div>
                    <h2 className="text-xl font-bold mb-2" style={{ color: 'var(--navy)' }}>
                        {t('grievance_registered')}
                    </h2>
                    <p className="text-sm mb-6" style={{ color: 'var(--text-secondary)' }}>
                        {t('grievance_registered_desc')}
                    </p>
                    <div className="flex items-center justify-center gap-2 text-sm font-semibold"
                        style={{ color: 'var(--navy)' }}>
                        <Loader2 className="animate-spin" size={16} /> {t('redirecting_tracking')}
                    </div>
                </div>
            </div>
        );
    }

    const canSubmit = title && description && location && !loading;
    const aiConfidence = classification?.confidence != null
        ? Math.round(classification.confidence <= 1 ? classification.confidence * 100 : classification.confidence)
        : null;

    return (
        <div className="max-w-5xl mx-auto py-6">

            {/* ── Page Header ── */}
            <div className="mb-6">
                <div className="breadcrumb mb-2">
                    <Link href="/">{t('home')}</Link>
                    <ChevronRight size={10} className="breadcrumb-sep" />
                    <span className="breadcrumb-current">{t('lodge_grievance')}</span>
                </div>
                <div className="flex items-center gap-2 mb-1">
                    <ShieldCheck size={18} style={{ color: 'var(--india-green)' }} />
                    <h1 className="text-2xl font-bold" style={{ color: 'var(--navy)' }}>
                        {t('report_civic_issue')}
                    </h1>
                </div>
                <p className="text-sm" style={{ color: 'var(--text-muted)' }}>
                    {t('mandatory_note')}
                </p>
            </div>

            <div className="flex flex-col lg:flex-row gap-6">

                {/* ── Main Form ── */}
                <div className="flex-1">
                    <form onSubmit={handleSubmit} noValidate>

                        {/* Section 1: Basic Info */}
                        <div className="gov-section mb-5">
                            <div className="gov-section-header">
                                <span className="gov-section-title">{t('lodge_sec1')}</span>
                            </div>
                            <div className="p-5 space-y-5">

                                {/* Title */}
                                <div>
                                    <label className="gov-label">
                                        {t('subject_title')} <span style={{ color: 'var(--error)' }}>*</span>
                                    </label>
                                    <input
                                        type="text"
                                        value={title}
                                        onChange={e => setTitle(e.target.value)}
                                        className="gov-input"
                                        placeholder={t('subject_placeholder')}
                                        maxLength={200}
                                    />
                                    <p className="text-[11px] mt-1" style={{ color: 'var(--text-muted)' }}>
                                        {t('characters_count', { count: title.length })}
                                    </p>
                                </div>

                                {/* Description */}
                                <div>
                                    <label className="gov-label">
                                        {t('description')} <span style={{ color: 'var(--error)' }}>*</span>
                                    </label>
                                    <textarea
                                        value={description}
                                        onChange={e => setDescription(e.target.value)}
                                        className="gov-input resize-none"
                                        rows={5}
                                        placeholder={t('describe_issue')}
                                    />
                                    {description.length >= 15 && (
                                        <div className="flex items-center gap-1.5 mt-1.5 text-[11px]"
                                            style={{ color: 'var(--india-green)' }}>
                                            <Activity size={11} />
                                            {t('ai_analysing')}
                                        </div>
                                    )}
                                </div>
                            </div>
                        </div>

                        {/* Section 2: Location */}
                        <div className="gov-section mb-5">
                            <div className="gov-section-header">
                                <span className="gov-section-title">{t('lodge_sec2')}</span>
                            </div>
                            <div className="p-5 space-y-5">

                                <div>
                                    <label className="gov-label">
                                        {t('address_location')} <span style={{ color: 'var(--error)' }}>*</span>
                                    </label>
                                    <div className="flex gap-2">
                                        <div className="relative flex-1">
                                            <MapPin
                                                size={15}
                                                className="absolute left-3 top-1/2 -translate-y-1/2"
                                                style={{ color: 'var(--text-muted)' }}
                                            />
                                            <input
                                                type="text"
                                                value={location}
                                                onChange={(e) => {
                                                    locationEditedRef.current = true;
                                                    setLocation(e.target.value);
                                                }}
                                                className="gov-input pl-9"
                                                placeholder={t('address_placeholder')}
                                            />
                                        </div>
                                        <button
                                            type="button"
                                            onClick={handleManualLocate}
                                            disabled={locationLoading}
                                            className="btn-outline flex items-center gap-1.5 text-sm flex-shrink-0 px-4 min-h-[44px]"
                                        >
                                            {locationLoading
                                                ? <Loader2 size={14} className="animate-spin" />
                                                : <Navigation size={14} />}
                                            {hasCoordinates ? t('gps_refresh') : t('locate')}
                                        </button>
                                    </div>

                                    {/* Live Auto-Geolocation Status Line (Zero-Pill Unboxed Metadata) */}
                                    <div className="mt-2 flex flex-wrap items-center justify-between gap-2 text-xs">
                                        {locationLoading ? (
                                            <span className="inline-flex items-center gap-1.5" style={{ color: 'var(--text-navy)' }}>
                                                <Loader2 size={12} className="animate-spin" />
                                                {t('gps_auto_detecting')}
                                            </span>
                                        ) : hasCoordinates ? (
                                            <div className="flex flex-wrap items-center gap-2 font-mono tabular-nums" style={{ color: 'var(--india-green)' }}>
                                                <span>{t('gps_locked_status')}</span>
                                                <span aria-hidden="true">·</span>
                                                <span>{coordinates.lat.toFixed(5)}, {coordinates.lng.toFixed(5)}</span>
                                                {coordinates.accuracy != null && (
                                                    <>
                                                        <span aria-hidden="true">·</span>
                                                        <span>{t('gps_accuracy', { meters: coordinates.accuracy })}</span>
                                                    </>
                                                )}
                                            </div>
                                        ) : geoStatus === 'denied' || permissionState === 'denied' ? (
                                            <span style={{ color: 'var(--saffron-dark)' }}>
                                                {t('gps_denied_fallback')}
                                            </span>
                                        ) : geoStatus === 'cleared' ? (
                                            <span style={{ color: 'var(--text-muted)' }}>
                                                {t('gps_cleared_notice')}
                                            </span>
                                        ) : (
                                            <span style={{ color: 'var(--text-muted)' }}>
                                                {t('gps_unavailable_fallback')}
                                            </span>
                                        )}

                                        <div className="flex items-center gap-3">
                                            {hasCoordinates ? (
                                                <button
                                                    type="button"
                                                    onClick={clearLocation}
                                                    className="text-[11px] font-semibold hover:underline cursor-pointer"
                                                    style={{ color: 'var(--text-muted)' }}
                                                >
                                                    {t('gps_clear')}
                                                </button>
                                            ) : (
                                                <button
                                                    type="button"
                                                    onClick={handleManualLocate}
                                                    disabled={locationLoading}
                                                    className="inline-flex items-center gap-1 text-[11px] font-semibold hover:underline cursor-pointer"
                                                    style={{ color: 'var(--text-navy)' }}
                                                >
                                                    <RefreshCw size={11} />
                                                    {t('gps_allow_retry')}
                                                </button>
                                            )}
                                        </div>
                                    </div>
                                </div>

                                <div>
                                    <label className="gov-label">
                                        {t('zone_ward')}
                                    </label>
                                    <input
                                        type="text"
                                        value={ward}
                                        onChange={(e) => {
                                            wardEditedRef.current = true;
                                            setWard(e.target.value);
                                        }}
                                        className="gov-input"
                                        placeholder={t('ward_placeholder')}
                                    />
                                </div>
                            </div>
                        </div>

                        {/* Section 3: Live Geotagged Camera Evidence (No Gallery Upload) */}
                        <div className="gov-section mb-5">
                            <div className="gov-section-header">
                                <span className="gov-section-title">{t('lodge_sec3')}</span>
                                <span className="text-[11px] tabular-nums" style={{ color: 'var(--text-muted)' }}>
                                    {t('geotagged_count', { count: images.length })}
                                </span>
                            </div>
                            <div className="p-5">
                                <GeotaggedCameraCapture
                                    coordinates={coordinates}
                                    onEnsureLocation={() =>
                                        requestLocation({ timeoutMs: 5000, enableHighAccuracy: true, resolveAddress: false })
                                    }
                                    onCapture={handleCameraCapture}
                                    disabled={loading}
                                    maxReached={images.length >= 3}
                                />
                                {images.length > 0 && (
                                    <div className="flex gap-3 flex-wrap mt-3">
                                        {images.map((img, idx) => (
                                            <div key={idx} className="relative group">
                                                <img
                                                    src={img.url}
                                                    alt={`Geotagged evidence ${idx + 1}`}
                                                    className="w-28 h-24 object-cover rounded-lg"
                                                    style={{ border: '1px solid var(--border)' }}
                                                />
                                                {img.geotag && (
                                                    <span
                                                        className="absolute bottom-1 left-1 right-1 text-[9px] font-mono tabular-nums px-1 py-0.5 rounded truncate"
                                                        style={{ background: 'rgba(0,0,0,0.78)', color: '#FF9442' }}
                                                    >
                                                        {img.geotag.lat.toFixed(4)}, {img.geotag.lng.toFixed(4)}
                                                    </span>
                                                )}
                                                <button
                                                    type="button"
                                                    onClick={() => removeImage(idx)}
                                                    className="absolute -top-1.5 -right-1.5 w-6 h-6 rounded-full flex items-center justify-center text-white cursor-pointer"
                                                    style={{ background: 'var(--error)' }}
                                                    aria-label={t('close')}
                                                >
                                                    <X size={12} />
                                                </button>
                                            </div>
                                        ))}
                                    </div>
                                )}
                            </div>
                        </div>

                        {/* Error */}
                        {error && (
                            <div className="gov-alert error mb-4">
                                <AlertCircle size={15} />
                                <span className="text-sm">{error}</span>
                            </div>
                        )}

                        {/* Privacy toggle */}
                        <div className="gov-card p-4 mb-5">
                            <label className="flex items-center justify-between cursor-pointer">
                                <div>
                                    <span className="text-sm font-semibold" style={{ color: 'var(--text-primary)' }}>
                                        {t('public_grievance')}
                                    </span>
                                    <p className="text-xs mt-0.5" style={{ color: 'var(--text-muted)' }}>
                                        {isPublic ? t('public_visible_hint') : t('private_visible_hint')}
                                    </p>
                                </div>
                                <input
                                    type="checkbox"
                                    checked={isPublic}
                                    onChange={(e) => setIsPublic(e.target.checked)}
                                    className="w-5 h-5 accent-[var(--navy)]"
                                />
                            </label>
                        </div>

                        {/* Submit */}
                        <button
                            type="submit"
                            disabled={!canSubmit}
                            className="btn-primary w-full py-3.5 text-base justify-center disabled:opacity-50 disabled:cursor-not-allowed"
                        >
                            {loading
                                ? <><Loader2 size={18} className="animate-spin" /> {t('submitting')}</>
                                : t('submit_grievance')
                            }
                        </button>
                    </form>
                </div>

                {/* ── Right Sidebar: AI Panel ── */}
                <div className="w-full lg:w-72 flex flex-col gap-4 flex-shrink-0">

                    {/* AI Classifier */}
                    <div className="gov-section">
                        <div className="gov-section-header">
                            <span className="gov-section-title flex items-center gap-1.5">
                                <Activity size={11} /> {t('ai_classifier')}
                            </span>
                            {(aiLoading || similarityLoading) && (
                                <span className="w-2 h-2 rounded-full animate-pulse" style={{ background: 'var(--navy)' }} />
                            )}
                        </div>
                        <div className="p-4 space-y-3">
                            <div className="flex justify-between items-center">
                                <span className="text-xs" style={{ color: 'var(--text-muted)' }}>{t('category')}</span>
                                <span className="text-xs font-semibold" style={{ color: 'var(--text-primary)' }}>
                                    {classification?.category
                                        ? tCategory(classification.category)
                                        : <span style={{ opacity: 0.5 }}>{t('waiting')}</span>}
                                </span>
                            </div>
                            <div className="gov-divider my-0" />
                            <div className="flex justify-between items-center">
                                <span className="text-xs" style={{ color: 'var(--text-muted)' }}>{t('priority')}</span>
                                {classification?.priority ? (
                                    <span className={`badge ${
                                        ['High', 'Critical'].includes(classification.priority) ? 'badge-critical' :
                                        classification.priority === 'Medium' ? 'badge-progress' : 'badge-resolved'
                                    }`}>
                                        {tPriority(classification.priority)}
                                    </span>
                                ) : (
                                    <span className="text-xs" style={{ opacity: 0.5, color: 'var(--text-muted)' }}>—</span>
                                )}
                            </div>
                            {aiConfidence && (
                                <>
                                    <div className="gov-divider my-0" />
                                    <div>
                                        <div className="flex justify-between text-xs mb-1"
                                            style={{ color: 'var(--text-muted)' }}>
                                            <span>{t('confidence')}</span>
                                            <span className="font-semibold" style={{ color: 'var(--navy)' }}>{aiConfidence}%</span>
                                        </div>
                                        <div className="priority-bar">
                                            <div className="priority-bar-fill medium"
                                                style={{ width: `${aiConfidence}%`, background: 'var(--navy)' }} />
                                        </div>
                                    </div>
                                </>
                            )}
                            {!classification && !aiLoading && (
                                <p className="text-[11px] text-center py-2" style={{ color: 'var(--text-muted)' }}>
                                    {t('ai_min_chars')}
                                </p>
                            )}
                        </div>
                    </div>

                    {/* Similar Complaints Warning */}
                    {similarComplaints.length > 0 && (
                        <div className="gov-section" style={{ borderTop: '3px solid var(--saffron)' }}>
                            <div className="gov-section-header">
                                <span className="gov-section-title flex items-center gap-1.5">
                                    <AlertTriangle size={11} /> {t('duplicate_check')}
                                </span>
                            </div>
                            <div className="p-4">
                                <div className="gov-alert warning mb-3 text-xs">
                                    <AlertTriangle size={13} />
                                    {t('similar_exist', { count: similarComplaints.length })}
                                </div>
                                <div className="space-y-2">
                                    {similarComplaints.slice(0, 2).map((comp, idx) => (
                                        <div key={idx} className="p-3 rounded-lg"
                                            style={{ background: 'var(--bg-section)', border: '1px solid var(--border)' }}>
                                            <p className="text-xs font-medium truncate mb-2"
                                                style={{ color: 'var(--text-primary)' }}>
                                                {comp.description}
                                            </p>
                                            <div className="flex justify-between items-center">
                                                <span className="badge badge-progress text-[10px]">
                                                    {t('match_pct', { pct: Math.round(comp.similarity_score * 100) })}
                                                </span>
                                                <button
                                                    type="button"
                                                    onClick={() => router.push(`/citizen/community?highlight=${comp.complaint_id}`)}
                                                    className="text-[11px] font-semibold flex items-center gap-1 cursor-pointer"
                                                    style={{ color: 'var(--navy)' }}
                                                >
                                                    {t('view')} <ExternalLink size={10} />
                                                </button>
                                            </div>
                                        </div>
                                    ))}
                                </div>
                            </div>
                        </div>
                    )}

                    {/* Guidelines */}
                    <div className="gov-card p-4">
                        <h4 className="text-xs font-bold uppercase tracking-wider mb-3"
                            style={{ color: 'var(--navy)' }}>
                            {t('submission_guidelines')}
                        </h4>
                        <ul className="text-xs space-y-2" style={{ color: 'var(--text-secondary)' }}>
                            {[
                                t('guideline_1'),
                                t('guideline_2'),
                                t('guideline_3'),
                                t('guideline_4'),
                            ].map((tip, i) => (
                                <li key={i} className="flex items-start gap-2">
                                    <span className="text-[10px] font-bold mt-0.5 flex-shrink-0"
                                        style={{ color: 'var(--saffron-dark)' }}>
                                        {i + 1}.
                                    </span>
                                    {tip}
                                </li>
                            ))}
                        </ul>
                    </div>
                </div>
            </div>
        </div>
    );
}
