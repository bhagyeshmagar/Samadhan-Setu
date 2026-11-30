'use client';

import { useState, useEffect, useCallback } from 'react';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useAuth } from '@/lib/auth';
import { useLanguage } from '@/lib/i18n';
import { complaintsAPI, getImageUrl } from '@/lib/api';
import Badge from '@/components/Badge';
import {
    MapPin, Heart, AlertTriangle, Loader2, RefreshCw,
    Activity, MessageSquare, ChevronRight, ShieldCheck,
    ZoomIn, X, Send, Trash2
} from 'lucide-react';

function extractPublicProofItems(complaint) {
    const items = [];
    const seen = new Set();
    const pushList = (list, label, badgeColor) => {
        (list || []).forEach((raw) => {
            const u = typeof raw === 'string' ? raw : raw?.url;
            if (!u || seen.has(u)) return;
            seen.add(u);
            items.push({ url: u, label, badgeColor });
        });
    };

    pushList(complaint.citizen_evidence || complaint.attachments, 'Reported', '#1e3a8a');
    pushList(complaint.inspection_images, 'Inspection', '#d97706');
    pushList(complaint.resolution_proof, 'Resolved', '#138808');
    pushList(complaint.verification_proof, 'Verified', '#0f766e');
    return items;
}

export default function CommunityFeed() {
    const { user } = useAuth();
    const { t, tCategory, locale } = useLanguage();
    const router = useRouter();
    const [complaints, setComplaints] = useState([]);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState('');
    const [actionBanner, setActionBanner] = useState('');
    const [sortBy, setSortBy] = useState('recent');
    const [category, setCategory] = useState('');
    const [upvoting, setUpvoting] = useState(null);
    const [zoomedItem, setZoomedItem] = useState(null);

    // Comments state
    const [openCommentsId, setOpenCommentsId] = useState(null);
    const [commentsById, setCommentsById] = useState({});
    const [commentsLoadingId, setCommentsLoadingId] = useState(null);
    const [commentDrafts, setCommentDrafts] = useState({});
    const [submittingCommentId, setSubmittingCommentId] = useState(null);
    const [deletingCommentId, setDeletingCommentId] = useState(null);

    const categories = [
        'All', 'Roads & Transport', 'Water Supply', 'Electricity',
        'Sanitation & Waste', 'Health & Safety', 'General'
    ];

    const fetchComplaints = useCallback(async () => {
        setLoading(true);
        setError('');
        try {
            const data = await complaintsAPI.getPublicFeed(
                category === 'All' ? '' : category,
                sortBy
            );
            setComplaints(data || []);
        } catch (err) {
            console.error('Fetch error:', err);
            setError(err.message || 'Failed to fetch public complaints');
            setComplaints([]);
        } finally {
            setLoading(false);
        }
    }, [category, sortBy]);

    useEffect(() => {
        let cancelled = false;
        Promise.resolve().then(() => {
            if (!cancelled) fetchComplaints();
        });
        return () => {
            cancelled = true;
        };
    }, [fetchComplaints]);

    const handleUpvote = async (id) => {
        if (!user) {
            router.push('/login');
            return;
        }

        setActionBanner('');
        setUpvoting(id);
        try {
            const res = await complaintsAPI.upvote(id);
            setComplaints(prev => prev.map(c =>
                c.id === id
                    ? {
                        ...c,
                        upvotes: res?.upvotes !== undefined ? res.upvotes : (c.upvotes || 0),
                        has_upvoted: res?.has_upvoted !== undefined ? res.has_upvoted : !c.has_upvoted,
                    }
                    : c
            ));
        } catch (err) {
            console.error('Upvote failed:', err);
            if (err.message?.includes('credentials')) {
                router.push('/login');
            } else if (err.message) {
                setActionBanner(err.message);
                setTimeout(() => setActionBanner(''), 4000);
            }
        } finally {
            setUpvoting(null);
        }
    };

    const handleToggleComments = async (complaintId) => {
        if (openCommentsId === complaintId) {
            setOpenCommentsId(null);
            return;
        }
        setOpenCommentsId(complaintId);
        if (!commentsById[complaintId]) {
            setCommentsLoadingId(complaintId);
            try {
                const res = await complaintsAPI.getComments(complaintId);
                setCommentsById(prev => ({ ...prev, [complaintId]: res?.comments || [] }));
            } catch (err) {
                setActionBanner(err.message || 'Failed to load comments');
            } finally {
                setCommentsLoadingId(null);
            }
        }
    };

    const handleAddComment = async (complaintId) => {
        if (!user) {
            router.push('/login');
            return;
        }
        const text = (commentDrafts[complaintId] || '').trim();
        if (!text) return;

        setActionBanner('');
        setSubmittingCommentId(complaintId);
        try {
            const created = await complaintsAPI.addComment(complaintId, text);
            setCommentsById(prev => ({
                ...prev,
                [complaintId]: [...(prev[complaintId] || []), created],
            }));
            setCommentDrafts(prev => ({ ...prev, [complaintId]: '' }));
            setComplaints(prev => prev.map(c =>
                c.id === complaintId
                    ? {
                        ...c,
                        comment_count: created?.comment_count !== undefined
                            ? created.comment_count
                            : (c.comment_count || 0) + 1,
                    }
                    : c
            ));
        } catch (err) {
            if (err.message?.includes('credentials')) {
                router.push('/login');
            } else {
                setActionBanner(err.message || 'Could not post comment');
            }
        } finally {
            setSubmittingCommentId(null);
        }
    };

    const handleDeleteComment = async (complaintId, commentId) => {
        setActionBanner('');
        setDeletingCommentId(commentId);
        try {
            const res = await complaintsAPI.deleteComment(complaintId, commentId);
            setCommentsById(prev => ({
                ...prev,
                [complaintId]: (prev[complaintId] || []).filter(cm => cm.id !== commentId),
            }));
            setComplaints(prev => prev.map(c =>
                c.id === complaintId
                    ? {
                        ...c,
                        comment_count: res?.comment_count !== undefined
                            ? res.comment_count
                            : Math.max((c.comment_count || 1) - 1, 0),
                    }
                    : c
            ));
        } catch (err) {
            setActionBanner(err.message || 'Could not delete comment');
        } finally {
            setDeletingCommentId(null);
        }
    };

    let trendingCategory = 'General';
    let resolutionRate = 0;
    if (complaints.length > 0) {
        const counts = complaints.reduce((acc, c) => {
            acc[c.category] = (acc[c.category] || 0) + 1;
            return acc;
        }, {});
        trendingCategory = Object.entries(counts).sort((a, b) => b[1] - a[1])[0]?.[0] || 'General';

        const resolvedCount = complaints.filter(c => ['resolved', 'closed'].includes((c.status || '').toLowerCase())).length;
        resolutionRate = Math.round((resolvedCount / complaints.length) * 100);
    }

    return (
        <div className="max-w-6xl mx-auto py-6">
            {/* ── Breadcrumb & Header ── */}
            <div className="flex flex-col sm:flex-row justify-between items-start sm:items-center gap-4 mb-6">
                <div>
                    <div className="breadcrumb mb-2">
                        <Link href="/">{t('home')}</Link>
                        <ChevronRight size={10} className="breadcrumb-sep" />
                        <span>{t('citizen_services')}</span>
                        <ChevronRight size={10} className="breadcrumb-sep" />
                        <span className="breadcrumb-current">{t('public_grievance_feed')}</span>
                    </div>
                    <h1 className="text-2xl font-bold" style={{ color: 'var(--navy)' }}>
                        {t('public_grievance_feed')}
                    </h1>
                    <p className="text-sm mt-0.5" style={{ color: 'var(--text-muted)' }}>
                        {t('community_subtitle')}
                    </p>
                </div>
                <button
                    onClick={fetchComplaints}
                    disabled={loading}
                    className="btn-ghost flex items-center gap-2 text-xs font-semibold"
                >
                    <RefreshCw size={14} className={loading ? 'animate-spin' : ''} />
                    {t('sync_feed')}
                </button>
            </div>

            {/* ── Top Highlights / Metrics Strip ── */}
            <div className="grid grid-cols-2 md:grid-cols-4 gap-4 mb-6">
                <div className="metric-card mc-navy">
                    <div className="metric-number tabular-nums">{complaints.length}</div>
                    <div className="metric-label">{t('public_issues_listed')}</div>
                </div>
                <div className="metric-card mc-saffron">
                    <div className="metric-number text-lg truncate" style={{ color: 'var(--text-saffron)' }}>
                        {tCategory(trendingCategory)}
                    </div>
                    <div className="metric-label">{t('high_activity_sector')}</div>
                </div>
                <div className="metric-card mc-green">
                    <div className="metric-number tabular-nums" style={{ color: 'var(--text-green)' }}>
                        {resolutionRate}%
                    </div>
                    <div className="metric-label">{t('community_resolution')}</div>
                </div>
                <div className="metric-card mc-navy flex flex-col justify-center">
                    <div className="flex items-center gap-1.5 text-xs font-bold mb-1" style={{ color: 'var(--navy)' }}>
                        <ShieldCheck size={16} style={{ color: 'var(--text-green)' }} />
                        <span>{t('public_accountability')}</span>
                    </div>
                    <p className="text-[11px] leading-tight" style={{ color: 'var(--text-muted)' }}>
                        {t('public_accountability_desc')}
                    </p>
                </div>
            </div>

            {/* ── Layout: Main Feed & Sidebar ── */}
            <div className="flex flex-col lg:flex-row gap-6">
                {/* Main Feed Column */}
                <div className="flex-1 min-w-0">
                    {/* Filter Bar */}
                    <div className="gov-card p-3 mb-6 flex flex-wrap items-center justify-between gap-3">
                        <div className="flex items-center gap-2">
                            <span className="text-xs font-bold uppercase tracking-wider" style={{ color: 'var(--text-secondary)' }}>
                                {t('category')}:
                            </span>
                            <select
                                value={category}
                                onChange={(e) => setCategory(e.target.value)}
                                className="gov-input text-xs py-1.5 px-3 rounded font-medium cursor-pointer w-auto"
                                style={{ minWidth: '160px' }}
                            >
                                {categories.map(cat => (
                                    <option key={cat} value={cat === 'All' ? '' : cat}>
                                        {tCategory(cat)}
                                    </option>
                                ))}
                            </select>
                        </div>

                        <div className="flex items-center gap-1.5 flex-wrap">
                            <span className="text-xs font-bold uppercase tracking-wider mr-1" style={{ color: 'var(--text-secondary)' }}>
                                {t('sort')}:
                            </span>
                            {[
                                { key: 'recent', label: t('sort_recent') },
                                { key: 'upvotes', label: t('sort_upvotes') },
                                { key: 'priority', label: t('sort_priority') }
                            ].map((sortOption) => {
                                const isActive = sortBy === sortOption.key;
                                return (
                                    <button
                                        key={sortOption.key}
                                        onClick={() => setSortBy(sortOption.key)}
                                        className="px-3 py-1.5 text-xs font-semibold rounded transition-colors cursor-pointer"
                                        style={{
                                            background: isActive ? 'var(--navy)' : 'var(--bg-section)',
                                            color: isActive ? 'var(--primary-ink)' : 'var(--text-secondary)',
                                            border: `1px solid ${isActive ? 'var(--navy)' : 'var(--border)'}`,
                                        }}
                                    >
                                        {sortOption.label}
                                    </button>
                                );
                            })}
                        </div>
                    </div>

                    {actionBanner && (
                        <div className="gov-alert warning mb-4 text-xs flex items-center justify-between gap-2">
                            <div className="flex items-center gap-2">
                                <AlertTriangle size={14} />
                                <span>{actionBanner}</span>
                            </div>
                            <button onClick={() => setActionBanner('')} className="cursor-pointer p-0.5">
                                <X size={13} />
                            </button>
                        </div>
                    )}

                    {/* Error Notice */}
                    {error && (
                        <div className="gov-alert error mb-6">
                            <AlertTriangle size={16} />
                            <div className="flex-1 flex justify-between items-center">
                                <span>{error}</span>
                                <button onClick={fetchComplaints} className="font-bold underline text-xs cursor-pointer">
                                    {t('retry')}
                                </button>
                            </div>
                        </div>
                    )}

                    {/* Loading State */}
                    {loading ? (
                        <div className="gov-card py-20 flex flex-col items-center justify-center gap-3">
                            <Loader2 className="animate-spin" size={32} style={{ color: 'var(--navy)' }} />
                            <p className="text-xs font-bold uppercase tracking-wider" style={{ color: 'var(--text-muted)' }}>
                                {t('loading_public_records')}
                            </p>
                        </div>
                    ) : complaints.length > 0 ? (
                        /* Complaints Feed List */
                        <div className="space-y-4">
                            {complaints.map((complaint) => {
                                const proofItems = extractPublicProofItems(complaint);
                                const isCommentsOpen = openCommentsId === complaint.id;
                                const postComments = commentsById[complaint.id] || [];
                                const isLiked = Boolean(complaint.has_upvoted);

                                return (
                                    <div key={complaint.id} className="gov-card p-5 transition-colors">
                                        <div className="flex flex-col sm:flex-row gap-5">

                                            {/* Like / Upvote Toggle Component */}
                                            <div className="flex sm:flex-col items-center justify-center gap-2 sm:w-20 flex-shrink-0 border-b sm:border-b-0 sm:border-r pb-3 sm:pb-0 sm:pr-4"
                                                style={{ borderColor: 'var(--border)' }}>
                                                <button
                                                    type="button"
                                                    onClick={() => handleUpvote(complaint.id)}
                                                    disabled={upvoting === complaint.id}
                                                    title={isLiked ? 'Click to remove like' : t('upvote_title')}
                                                    aria-pressed={isLiked}
                                                    className="p-2.5 rounded-lg border transition-all flex items-center justify-center cursor-pointer"
                                                    style={{
                                                        background: isLiked ? 'rgba(220, 38, 38, 0.12)' : 'var(--bg-section)',
                                                        borderColor: isLiked ? '#dc2626' : 'var(--border-mid)',
                                                        color: isLiked ? '#dc2626' : 'var(--text-secondary)',
                                                    }}
                                                >
                                                    {upvoting === complaint.id ? (
                                                        <Loader2 className="animate-spin" size={18} />
                                                    ) : (
                                                        <Heart
                                                            size={18}
                                                            fill={isLiked ? 'currentColor' : 'none'}
                                                        />
                                                    )}
                                                </button>
                                                <div className="text-center">
                                                    <div className="text-lg font-bold tabular-nums leading-none" style={{ color: 'var(--text-primary)' }}>
                                                        {complaint.upvotes || 0}
                                                    </div>
                                                    <div className="text-[9px] uppercase tracking-wider font-semibold mt-0.5"
                                                        style={{ color: isLiked ? '#dc2626' : 'var(--text-muted)' }}>
                                                        {isLiked ? 'Liked' : t('upvotes')}
                                                    </div>
                                                </div>
                                            </div>

                                            {/* Details */}
                                            <div className="flex-1 min-w-0">
                                                <div className="flex flex-wrap justify-between items-center gap-2 mb-2">
                                                    <div className="flex items-center gap-2 flex-wrap">
                                                        <span className="badge badge-normal font-semibold">
                                                            {tCategory(complaint.category || 'General')}
                                                        </span>
                                                        {['critical', 'high'].includes((complaint.priority || '').toLowerCase()) && (
                                                            <span className="badge badge-critical flex items-center gap-1">
                                                                <AlertTriangle size={12} /> {t('critical_priority')}
                                                            </span>
                                                        )}
                                                    </div>
                                                    <div className="flex items-center gap-3 text-xs" style={{ color: 'var(--text-muted)' }}>
                                                        <span>
                                                            {complaint.created_at
                                                                ? new Date(complaint.created_at).toLocaleDateString(locale, { day: '2-digit', month: 'short', year: 'numeric' })
                                                                : '—'}
                                                        </span>
                                                        <Badge status={complaint.status} />
                                                    </div>
                                                </div>

                                                <h3 className="text-base font-bold mb-1 leading-snug" style={{ color: 'var(--navy)' }}>
                                                    {complaint.title || complaint.description?.substring(0, 80) || t('lodge_grievance')}
                                                </h3>

                                                <p className="text-sm leading-relaxed mb-3" style={{ color: 'var(--text-secondary)' }}>
                                                    {complaint.description}
                                                </p>

                                                {/* Proof Image Gallery */}
                                                {proofItems.length > 0 && (
                                                    <div className="mb-3 flex gap-2.5 flex-wrap">
                                                        {proofItems.slice(0, 4).map((item, idx) => (
                                                            <button
                                                                key={`${item.url}-${idx}`}
                                                                type="button"
                                                                onClick={() => setZoomedItem({ complaint, item })}
                                                                className="relative w-28 h-24 rounded-lg border overflow-hidden group cursor-pointer shrink-0"
                                                                style={{ borderColor: 'var(--border-mid)', background: 'var(--bg-section)' }}
                                                            >
                                                                {/* eslint-disable-next-line @next/next/no-img-element */}
                                                                <img
                                                                    src={getImageUrl(item.url)}
                                                                    alt={`${item.label} proof ${idx + 1}`}
                                                                    referrerPolicy="no-referrer"
                                                                    className="w-full h-full object-cover group-hover:scale-105 transition-transform"
                                                                />
                                                                <span
                                                                    className="absolute top-1 left-1 px-1.5 py-0.5 rounded text-[9px] font-bold uppercase tracking-wider text-white"
                                                                    style={{ background: item.badgeColor }}
                                                                >
                                                                    {item.label}
                                                                </span>
                                                                <span className="absolute bottom-1 right-1 p-0.5 rounded bg-black/70 text-white opacity-80 group-hover:opacity-100">
                                                                    <ZoomIn size={11} />
                                                                </span>
                                                            </button>
                                                        ))}
                                                        {proofItems.length > 4 && (
                                                            <button
                                                                type="button"
                                                                onClick={() => setZoomedItem({ complaint, item: proofItems[4] })}
                                                                className="w-24 h-24 rounded-lg border flex items-center justify-center text-xs font-bold cursor-pointer"
                                                                style={{ background: 'var(--bg-section)', borderColor: 'var(--border)', color: 'var(--text-muted)' }}
                                                            >
                                                                +{proofItems.length - 4} more
                                                            </button>
                                                        )}
                                                    </div>
                                                )}

                                                {/* Metadata & Comment Toggle Bar */}
                                                <div className="flex flex-wrap items-center justify-between gap-2 text-xs pt-3 border-t"
                                                    style={{ color: 'var(--text-muted)', borderColor: 'var(--border)' }}>
                                                    <div className="flex items-center gap-1.5 truncate max-w-md">
                                                        <MapPin size={14} className="flex-shrink-0" style={{ color: 'var(--navy)' }} />
                                                        <span className="truncate">{complaint.location || '—'}</span>
                                                    </div>

                                                    <div className="flex items-center gap-4">
                                                        <button
                                                            type="button"
                                                            onClick={() => handleToggleComments(complaint.id)}
                                                            className="flex items-center gap-1.5 font-semibold cursor-pointer hover:underline"
                                                            style={{ color: isCommentsOpen ? 'var(--navy)' : 'var(--text-secondary)' }}
                                                        >
                                                            <MessageSquare size={14} />
                                                            <span>{complaint.comment_count || 0} Comments</span>
                                                        </button>

                                                        <span className="font-mono text-[11px]" style={{ color: 'var(--text-muted)' }}>
                                                            #{complaint.complaint_number || complaint.id?.substring(0, 8)}
                                                        </span>
                                                    </div>
                                                </div>

                                                {/* Collapsible Comments Section */}
                                                {isCommentsOpen && (
                                                    <div
                                                        className="mt-3 pt-3 border-t space-y-3"
                                                        style={{ borderColor: 'var(--border)' }}
                                                    >
                                                        {commentsLoadingId === complaint.id ? (
                                                            <div className="flex items-center gap-2 text-xs py-2" style={{ color: 'var(--text-muted)' }}>
                                                                <Loader2 size={14} className="animate-spin" />
                                                                <span>Loading comments…</span>
                                                            </div>
                                                        ) : (
                                                            <>
                                                                {postComments.length === 0 ? (
                                                                    <p className="text-xs italic" style={{ color: 'var(--text-muted)' }}>
                                                                        No comments yet. Be the first to share an update or feedback.
                                                                    </p>
                                                                ) : (
                                                                    <div className="space-y-2.5">
                                                                        {postComments.map((cm) => (
                                                                            <div key={cm.id} className="flex gap-2.5 items-start">
                                                                                <div
                                                                                    className="w-7 h-7 rounded-full flex items-center justify-center text-xs font-bold shrink-0"
                                                                                    style={{ background: 'var(--navy)', color: 'white' }}
                                                                                >
                                                                                    {(cm.user_name || 'C')[0].toUpperCase()}
                                                                                </div>
                                                                                <div
                                                                                    className="flex-1 min-w-0 p-2.5 rounded-lg border"
                                                                                    style={{ background: 'var(--bg-section)', borderColor: 'var(--border)' }}
                                                                                >
                                                                                    <div className="flex items-center justify-between gap-2">
                                                                                        <div className="flex items-center gap-1.5 min-w-0">
                                                                                            <span className="text-xs font-bold truncate" style={{ color: 'var(--text-primary)' }}>
                                                                                                {cm.user_name}
                                                                                            </span>
                                                                                            {cm.user_role && cm.user_role !== 'citizen' && (
                                                                                                <span
                                                                                                    className="text-[9px] uppercase font-bold px-1.5 py-0.2 rounded"
                                                                                                    style={{ background: 'var(--navy-light)', color: 'var(--navy)' }}
                                                                                                >
                                                                                                    {cm.user_role.replace(/_/g, ' ')}
                                                                                                </span>
                                                                                            )}
                                                                                        </div>
                                                                                        <div className="flex items-center gap-2 shrink-0">
                                                                                            <span className="text-[10px]" style={{ color: 'var(--text-muted)' }}>
                                                                                                {cm.created_at
                                                                                                    ? new Date(cm.created_at).toLocaleString(locale, { day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit' })
                                                                                                    : ''}
                                                                                            </span>
                                                                                            {cm.can_delete && (
                                                                                                <button
                                                                                                    type="button"
                                                                                                    onClick={() => handleDeleteComment(complaint.id, cm.id)}
                                                                                                    disabled={deletingCommentId === cm.id}
                                                                                                    className="text-[11px] inline-flex items-center gap-1 cursor-pointer hover:text-red-600"
                                                                                                    style={{ color: 'var(--text-muted)' }}
                                                                                                    title="Delete comment"
                                                                                                >
                                                                                                    <Trash2 size={12} />
                                                                                                </button>
                                                                                            )}
                                                                                        </div>
                                                                                    </div>
                                                                                    <p className="text-xs mt-1 leading-relaxed break-words" style={{ color: 'var(--text-secondary)' }}>
                                                                                        {cm.body}
                                                                                    </p>
                                                                                </div>
                                                                            </div>
                                                                        ))}
                                                                    </div>
                                                                )}

                                                                {user ? (
                                                                    <div className="flex gap-2 items-center pt-1">
                                                                        <div
                                                                            className="w-7 h-7 rounded-full flex items-center justify-center text-xs font-bold shrink-0"
                                                                            style={{ background: 'var(--saffron)', color: 'white' }}
                                                                        >
                                                                            {(user.name || user.email || 'Y')[0].toUpperCase()}
                                                                        </div>
                                                                        <input
                                                                            type="text"
                                                                            value={commentDrafts[complaint.id] || ''}
                                                                            onChange={(e) =>
                                                                                setCommentDrafts(prev => ({ ...prev, [complaint.id]: e.target.value }))
                                                                            }
                                                                            onKeyDown={(e) => {
                                                                                if (e.key === 'Enter' && !e.shiftKey) {
                                                                                    e.preventDefault();
                                                                                    handleAddComment(complaint.id);
                                                                                }
                                                                            }}
                                                                            placeholder="Write a comment or community update..."
                                                                            className="gov-input text-xs flex-1 py-2 px-3 rounded-lg"
                                                                            maxLength={1000}
                                                                        />
                                                                        <button
                                                                            type="button"
                                                                            onClick={() => handleAddComment(complaint.id)}
                                                                            disabled={!commentDrafts[complaint.id]?.trim() || submittingCommentId === complaint.id}
                                                                            className="btn-gov-primary text-xs px-3 py-2 flex items-center gap-1 cursor-pointer disabled:opacity-50"
                                                                        >
                                                                            {submittingCommentId === complaint.id ? (
                                                                                <Loader2 size={13} className="animate-spin" />
                                                                            ) : (
                                                                                <Send size={13} />
                                                                            )}
                                                                            <span>Post</span>
                                                                        </button>
                                                                    </div>
                                                                ) : (
                                                                    <p className="text-xs" style={{ color: 'var(--text-muted)' }}>
                                                                        <button
                                                                            type="button"
                                                                            onClick={() => router.push('/login')}
                                                                            className="underline cursor-pointer font-semibold"
                                                                            style={{ color: 'var(--navy)' }}
                                                                        >
                                                                            Sign in
                                                                        </button>{' '}
                                                                        to join the discussion.
                                                                    </p>
                                                                )}
                                                            </>
                                                        )}
                                                    </div>
                                                )}
                                            </div>
                                        </div>
                                    </div>
                                );
                            })}
                        </div>
                    ) : (
                        /* Empty State */
                        <div className="gov-card text-center py-16 px-4">
                            <div className="w-14 h-14 rounded-full flex items-center justify-center mx-auto mb-4"
                                style={{ background: 'var(--bg-section)', color: 'var(--text-muted)' }}>
                                <MessageSquare size={26} />
                            </div>
                            <h3 className="text-lg font-bold mb-1" style={{ color: 'var(--text-primary)' }}>
                                {t('no_grievances_found')}
                            </h3>
                            <p className="text-xs max-w-md mx-auto mb-6" style={{ color: 'var(--text-muted)' }}>
                                {t('no_grievances_found_desc')}
                            </p>
                            <button
                                onClick={() => router.push(user ? '/citizen/lodge' : '/login')}
                                className="btn-gov-primary text-xs"
                            >
                                {user ? t('lodge_grievance') : t('signin_to_lodge')}
                            </button>
                        </div>
                    )}
                </div>

                {/* Right Sidebar */}
                <div className="w-full lg:w-80 flex-shrink-0 space-y-6">
                    <div className="gov-section">
                        <div className="gov-section-header">
                            <span className="gov-section-title flex items-center gap-2">
                                <Activity size={14} /> {t('ward_intelligence')}
                            </span>
                        </div>
                        <div className="p-4 space-y-4 text-xs">
                            <div className="p-3 rounded border" style={{ background: 'var(--bg-section)', borderColor: 'var(--border)' }}>
                                <span className="text-[10px] uppercase font-bold block mb-1" style={{ color: 'var(--text-muted)' }}>
                                    {t('high_grievance_category')}
                                </span>
                                <span className="text-sm font-bold" style={{ color: 'var(--text-primary)' }}>
                                    {tCategory(trendingCategory)}
                                </span>
                            </div>

                            <div className="p-3 rounded border" style={{ background: 'var(--bg-section)', borderColor: 'var(--border)' }}>
                                <span className="text-[10px] uppercase font-bold block mb-1" style={{ color: 'var(--text-muted)' }}>
                                    {t('community_resolution_rate')}
                                </span>
                                <div className="text-lg font-bold tabular-nums mb-1" style={{ color: 'var(--text-green)' }}>
                                    {resolutionRate}%
                                </div>
                                <div className="priority-bar">
                                    <div
                                        className="priority-bar-fill"
                                        style={{
                                            width: `${resolutionRate}%`,
                                            background: resolutionRate >= 70 ? 'var(--india-green)' : 'var(--saffron)'
                                        }}
                                    />
                                </div>
                            </div>

                            <div className="p-3 rounded border leading-relaxed"
                                style={{ background: 'var(--navy-light)', borderColor: 'var(--border-mid)', color: 'var(--text-primary)' }}>
                                <span className="font-bold block mb-1" style={{ color: 'var(--navy)' }}>
                                    {t('citizen_advisory')}:
                                </span>
                                {t('citizen_advisory_desc')}
                            </div>
                        </div>
                    </div>

                    <div className="gov-card p-4 text-xs space-y-2" style={{ color: 'var(--text-secondary)' }}>
                        <h4 className="font-bold uppercase tracking-wider text-[11px]" style={{ color: 'var(--navy)' }}>
                            {t('redressal_guarantee')}
                        </h4>
                        <p className="leading-relaxed">
                            {t('redressal_guarantee_desc')}
                        </p>
                    </div>
                </div>
            </div>

            {/* Proof Image Lightbox Modal */}
            {zoomedItem && (
                <div
                    className="fixed inset-0 z-[60] bg-black/85 flex items-center justify-center p-6"
                    onClick={() => setZoomedItem(null)}
                >
                    <div className="max-w-3xl w-full space-y-2.5" onClick={(e) => e.stopPropagation()}>
                        <div className="flex items-center justify-between text-white text-xs">
                            <span className="font-semibold">
                                {zoomedItem.item.label} Proof · {zoomedItem.complaint.title}
                            </span>
                            <button
                                type="button"
                                onClick={() => setZoomedItem(null)}
                                className="p-1.5 rounded bg-white/15 hover:bg-white/25 cursor-pointer"
                                aria-label="Close image preview"
                            >
                                <X size={16} />
                            </button>
                        </div>
                        {/* eslint-disable-next-line @next/next/no-img-element */}
                        <img
                            src={getImageUrl(zoomedItem.item.url)}
                            alt={`${zoomedItem.item.label} proof`}
                            referrerPolicy="no-referrer"
                            className="w-full max-h-[78vh] object-contain rounded-lg border border-white/20 bg-black"
                        />
                    </div>
                </div>
            )}
        </div>
    );
}
