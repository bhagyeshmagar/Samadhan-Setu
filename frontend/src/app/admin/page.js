'use client';

import { useState, useEffect, useCallback } from 'react';
import { useRouter } from 'next/navigation';
import Link from 'next/link';
import { useAuth } from '@/lib/auth';
import { useLanguage } from '@/lib/i18n';
import { adminAPI, aiAPI, getImageUrl } from '@/lib/api';
import { useAIServices } from '@/hooks/useAIServices';
import DeadlineTimer from '@/components/DeadlineTimer';
import {
    BarChart3, AlertTriangle, CheckCircle, Loader2,
    Sparkles, Activity, Cpu, ShieldCheck, RefreshCw,
    ChevronRight, TrendingUp, Users, Clock, CheckCircle2, ZoomIn, X, Settings
} from 'lucide-react';

/* ── Small helper: model status badge ── */
function ModelBadge({ available }) {
    return available ? (
        <span className="badge badge-resolved">
            <span className="badge-dot" /> ONLINE
        </span>
    ) : (
        <span className="badge badge-critical">
            <span className="badge-dot" /> OFFLINE
        </span>
    );
}

/* ── Page section wrapper ── */
function Section({ title, icon, children, action }) {
    return (
        <div className="gov-section mb-6">
            <div className="gov-section-header">
                <span className="gov-section-title flex items-center gap-2">
                    {icon} {title}
                </span>
                {action}
            </div>
            <div className="p-5">{children}</div>
        </div>
    );
}

export default function AdminDashboard() {
    const { user, loading: authLoading } = useAuth();
    const { t, tCategory, tPriority } = useLanguage();
    const router = useRouter();

    const [stats, setStats] = useState(null);
    const [summary, setSummary] = useState(null);
    const [departments, setDepartments] = useState([]);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState('');
    const [modelHealth, setModelHealth] = useState(null);
    const [overrideStats, setOverrideStats] = useState(null);
    const [recentComplaints, setRecentComplaints] = useState([]);
    const [zoomedProofUrl, setZoomedProofUrl] = useState(null);
    const [slaSweepResult, setSlaSweepResult] = useState(null);
    const [runningSweep, setRunningSweep] = useState(false);

    const handleRunSlaSweep = async () => {
        try {
            setRunningSweep(true);
            const res = await adminAPI.runSlaSweep();
            setSlaSweepResult(res);
            await fetchData();
        } catch (err) {
            console.error('SLA sweep failed:', err);
        } finally {
            setRunningSweep(false);
        }
    };

    const { getInsights, insights, loading: insightsLoading } = useAIServices();

    useEffect(() => {
        if (!authLoading && (!user || (user.role !== 'admin' && user.role !== 'super_admin'))) {
            router.push('/login');
        }
    }, [user, authLoading, router]);

    const fetchData = useCallback(async () => {
        try {
            const [statsData, summaryData, deptsData] = await Promise.all([
                adminAPI.getStats(),
                adminAPI.getSummary(),
                adminAPI.getDepartments()
            ]);
            setStats(statsData);
            setSummary(summaryData);
            setDepartments(deptsData);
            getInsights();
            aiAPI.getModelHealth().then(d => setModelHealth(d)).catch(() => {});
            aiAPI.getOverrideStats().then(d => setOverrideStats(d)).catch(() => {});
            adminAPI.getComplaints().then(d => setRecentComplaints(d?.complaints || d || [])).catch(() => {});
        } catch (err) {
            setError(err.message || 'Failed to fetch data');
        } finally {
            setLoading(false);
        }
    }, [getInsights]);

    useEffect(() => {
        if (user?.role === 'admin' || user?.role === 'super_admin') fetchData();
    }, [fetchData, user]);

    if (authLoading || loading) {
        return (
            <div className="flex justify-center items-center h-[60vh]">
                <div className="flex flex-col items-center gap-3">
                    <Loader2 className="animate-spin" size={32} style={{ color: 'var(--navy)' }} />
                    <p className="text-sm" style={{ color: 'var(--text-muted)' }}>{t('loading')}</p>
                </div>
            </div>
        );
    }

    const highPriorityZones = [
        'Ward 12 - Market Area',
        'Sector 4 - Housing Board',
        'MG Road - Commercial'
    ];

    const resRate = summary?.resolution_rate || 0;

    return (
        <div className="max-w-6xl mx-auto py-6">

            {/* ── Page Header ── */}
            <div className="flex flex-col sm:flex-row justify-between items-start sm:items-center gap-4 mb-6">
                <div>
                    {/* Breadcrumb */}
                    <div className="breadcrumb mb-2">
                        <Link href="/">{t('home')}</Link>
                        <ChevronRight size={10} className="breadcrumb-sep" />
                        <span className="breadcrumb-current">{t('admin_oversight')}</span>
                    </div>
                    <h1 className="text-2xl font-bold" style={{ color: 'var(--navy)' }}>
                        {t('oversight_dashboard')}
                    </h1>
                    <p className="text-sm mt-0.5" style={{ color: 'var(--text-muted)' }}>
                        {t('oversight_sub')}
                    </p>
                </div>

                <div className="flex flex-wrap items-center gap-3">
                    <button
                        onClick={handleRunSlaSweep}
                        disabled={runningSweep}
                        className="btn-primary text-xs px-4 py-2 rounded-xl disabled:opacity-50"
                    >
                        {runningSweep ? (
                            <>
                                <Loader2 size={13} className="animate-spin" /> {t('running_sla_sweep')}
                            </>
                        ) : (
                            t('trigger_sla_sweep')
                        )}
                    </button>
                    {slaSweepResult && (
                        <span className="text-xs px-3 py-1.5 rounded-lg border font-medium"
                            style={{ background: 'var(--status-resolved-bg)', borderColor: 'var(--india-green)', color: 'var(--text-green)' }}>
                            {slaSweepResult.warned_75_pct ?? 0} Warned (75%) · {slaSweepResult.breached_escalated ?? 0} Escalated · {slaSweepResult.auto_closed_7d ?? 0} Auto-Closed
                        </span>
                    )}
                    <div className="flex items-center gap-2 px-3 py-1.5 rounded-full text-xs font-bold"
                        style={{ background: 'var(--india-green-light)', color: 'var(--text-green)', border: '1px solid var(--india-green)' }}>
                        <span className="w-1.5 h-1.5 rounded-full bg-current animate-pulse" />
                        {t('system_online')}
                    </div>
                    <button
                        onClick={fetchData}
                        className="btn-ghost flex items-center gap-1.5 text-xs"
                        title={t('refresh')}
                    >
                        <RefreshCw size={13} /> {t('refresh')}
                    </button>
                </div>
            </div>

            {/* ── Error ── */}
            {error && (
                <div className="gov-alert error mb-6">
                    <AlertTriangle size={16} />
                    <div className="flex-1">
                        <span>{error}</span>
                        <button onClick={fetchData} className="ml-3 underline text-xs font-bold cursor-pointer">{t('retry')}</button>
                    </div>
                </div>
            )}

            {/* ── Top Metrics ── */}
            <div className="grid grid-cols-2 md:grid-cols-5 gap-4 mb-6">
                <div className="metric-card mc-navy">
                    <div className="metric-number tabular-nums">{summary?.total_complaints ?? '—'}</div>
                    <div className="metric-label">{t('dashboard_summary')}</div>
                </div>
                <div className="metric-card mc-critical">
                    <div className="metric-number tabular-nums" style={{ color: 'var(--status-critical)' }}>{summary?.active_complaints ?? '—'}</div>
                    <div className="metric-label">{t('active_complaints')}</div>
                </div>
                <div className="metric-card mc-green">
                    <div className="metric-number tabular-nums" style={{ color: 'var(--text-green)' }}>{summary?.resolved_complaints ?? '—'}</div>
                    <div className="metric-label">{t('total_resolved')}</div>
                </div>
                <div className="metric-card mc-saffron">
                    <div className="metric-number tabular-nums">
                        {summary?.tasks_completed ?? '—'}
                        <span className="text-base font-medium" style={{ color: 'var(--text-muted)' }}>
                            /{summary?.total_tasks ?? '?'}
                        </span>
                    </div>
                    <div className="metric-label">{t('assigned_actions')}</div>
                </div>
                <div className="metric-card mc-navy">
                    <div className="metric-number tabular-nums">{resRate}<span className="text-xl">%</span></div>
                    <div className="metric-label">{t('community_resolution_rate')}</div>
                    <div className="priority-bar mt-2">
                        <div className="priority-bar-fill" style={{
                            width: `${resRate}%`,
                            background: resRate >= 80 ? 'var(--india-green)' : resRate >= 50 ? 'var(--saffron)' : 'var(--status-critical)'
                        }} />
                    </div>
                </div>
            </div>

            {/* ── AI Insights + Categorical Distribution ── */}
            <div className="grid md:grid-cols-2 gap-6 mb-6">

                {/* AI Insights */}
                <Section title="AI Neural Insights" icon={<Sparkles size={12} />}>
                    {insightsLoading ? (
                        <div className="flex items-center gap-3 py-6 text-sm" style={{ color: 'var(--text-muted)' }}>
                            <Loader2 className="animate-spin" size={16} />
                            Synthesising pattern data…
                        </div>
                    ) : insights && insights.length > 0 ? (
                        <div className="space-y-3">
                            {insights.map((insight, idx) => (
                                <div key={idx} className="gov-card p-4">
                                    <div className="flex items-start justify-between gap-2 mb-2">
                                        <h4 className="text-sm font-semibold" style={{ color: 'var(--text-primary)' }}>
                                            {insight.insight_name || insight.title}
                                        </h4>
                                        <span className="badge badge-progress shrink-0">{insight.category}</span>
                                    </div>
                                    <p className="text-xs leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
                                        <strong>{insight.support_count ?? insight.count ?? 0}</strong> parallel anomalies across{' '}
                                        {insight.locations?.filter(Boolean).length > 0 ? insight.locations.filter(Boolean).join(', ') : 'multiple wards'}.
                                    </p>
                                    {insight.top_keywords?.length > 0 && (
                                        <div className="flex flex-wrap gap-1.5 mt-2">
                                            {insight.top_keywords.map((kw, k) => (
                                                <span key={k} className="text-[10px] px-2 py-0.5 rounded font-medium"
                                                    style={{ background: 'var(--navy-light)', color: 'var(--navy)' }}>
                                                    {kw}
                                                </span>
                                            ))}
                                        </div>
                                    )}
                                </div>
                            ))}
                        </div>
                    ) : (
                        <div className="flex flex-col items-center py-8 text-center">
                            <Activity size={24} style={{ color: 'var(--border-mid)' }} className="mb-2" />
                            <p className="text-sm" style={{ color: 'var(--text-muted)' }}>No significant anomalies detected</p>
                        </div>
                    )}
                </Section>

                {/* Category Distribution */}
                <Section title="Distribution by Category" icon={<BarChart3 size={12} />}>
                    <div className="space-y-4">
                        {stats?.by_category ? Object.entries(stats.by_category).map(([cat, count]) => {
                            const total = stats.total || 1;
                            const pct = Math.round((count / total) * 100);
                            return (
                                <div key={cat}>
                                    <div className="flex justify-between text-xs mb-1">
                                        <span className="font-medium" style={{ color: 'var(--text-primary)' }}>{cat}</span>
                                        <span style={{ color: 'var(--text-muted)' }}>{count} ({pct}%)</span>
                                    </div>
                                    <div className="priority-bar">
                                        <div
                                            className="priority-bar-fill medium"
                                            style={{ width: `${pct}%`, background: 'var(--navy)' }}
                                        />
                                    </div>
                                </div>
                            );
                        }) : (
                            <p className="text-sm" style={{ color: 'var(--text-muted)' }}>No category data available.</p>
                        )}
                    </div>
                </Section>
            </div>

            {/* ── Priority + High Priority Zones ── */}
            <div className="grid md:grid-cols-2 gap-6 mb-6">

                {/* Urgency / Priority */}
                <Section title={t('priority')} icon={<TrendingUp size={12} />}>
                    <div className="grid grid-cols-4 gap-3">
                        {[
                            { label: t('priority_critical'), count: (stats?.by_priority?.critical ?? stats?.by_priority?.Critical ?? 0), color: 'var(--status-critical)' },
                            { label: t('priority_high'), count: (stats?.by_priority?.high ?? stats?.by_priority?.High ?? 0), color: 'var(--text-saffron)' },
                            { label: t('priority_medium'), count: (stats?.by_priority?.medium ?? stats?.by_priority?.Medium ?? 0), color: 'var(--navy)' },
                            { label: t('priority_low'), count: (stats?.by_priority?.low ?? stats?.by_priority?.Low ?? 0), color: 'var(--text-green)' },
                        ].map(p => (
                            <div key={p.label} className="gov-card p-3 text-center"
                                style={{ borderTop: `3px solid ${p.color}` }}>
                                <div className="text-xl font-bold tabular-nums mb-1" style={{ color: p.color }}>
                                    {p.count ?? '—'}
                                </div>
                                <div className="text-[10px] font-bold uppercase tracking-wider" style={{ color: 'var(--text-muted)' }}>
                                    {p.label}
                                </div>
                            </div>
                        ))}
                    </div>
                </Section>

                {/* Sample Distribution Watchlist */}
                <Section title={t('high_activity_sector')} icon={<AlertTriangle size={12} />}>
                    <div className="space-y-2">
                        {highPriorityZones.map((zone, i) => (
                            <div key={i}
                                className="flex items-center justify-between px-3 py-2.5 rounded-lg text-sm"
                                style={{ background: i === 0 ? 'var(--status-critical-bg)' : 'var(--bg-section)', border: '1px solid var(--border)' }}>
                                <span className="font-medium" style={{ color: 'var(--text-primary)' }}>{zone}</span>
                                <span className="badge badge-critical">
                                    <span className="badge-dot" /> {t('priority_high')}
                                </span>
                            </div>
                        ))}
                    </div>
                </Section>
            </div>

            {/* ── Collector Statutory SLA Countdown Monitoring ── */}
            <div className="mb-6">
                <Section
                    title={t('sla_target')}
                    icon={<Clock size={12} />}
                    action={
                        <span className="text-[11px] font-bold" style={{ color: 'var(--text-muted)' }}>
                            3d | 7d | 21d
                        </span>
                    }
                >
                    {recentComplaints.length > 0 ? (
                        <div className="space-y-3">
                            {recentComplaints.slice(0, 5).map(c => {
                                const priorityLower = (c.priority || 'medium').toLowerCase();
                                const pBadge = ['critical', 'high'].includes(priorityLower)
                                    ? 'badge-critical'
                                    : priorityLower === 'medium'
                                        ? 'badge-progress'
                                        : 'badge-closed';
                                return (
                                    <div key={c.id} className="p-3.5 rounded-lg border transition-colors"
                                        style={{ background: 'var(--bg-section)', borderColor: 'var(--border)' }}>
                                        <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2 mb-2">
                                            <div className="flex items-center gap-2 flex-wrap">
                                                <span className="font-mono text-xs font-bold px-2 py-0.5 rounded"
                                                    style={{ background: 'var(--navy-light)', color: 'var(--navy)' }}>
                                                    #{c.id?.substring(0, 8)}
                                                </span>
                                                <span className="text-xs font-bold" style={{ color: 'var(--text-primary)' }}>
                                                    {c.title || tCategory(c.category)}
                                                </span>
                                                <span className="text-[11px]" style={{ color: 'var(--text-muted)' }}>
                                                    {c.ward || t('cat_general')}
                                                </span>
                                                <span className={`badge ${pBadge} text-[10px]`}>
                                                    {tPriority(c.priority)}
                                                </span>
                                            </div>
                                            <DeadlineTimer
                                                deadline={c.deadline}
                                                createdAt={c.created_at}
                                                priority={c.priority}
                                                status={c.status}
                                                resolvedAt={c.resolved_at}
                                                compact={true}
                                            />
                                        </div>
                                        <DeadlineTimer
                                            deadline={c.deadline}
                                            createdAt={c.created_at}
                                            priority={c.priority}
                                            status={c.status}
                                            resolvedAt={c.resolved_at}
                                            showProgressBar={true}
                                        />
                                        {(() => {
                                            const imgs = [
                                                ...(c.attachments || []),
                                                ...(c.inspection_images || []),
                                                ...(c.resolution_proof || []),
                                                ...(c.verification_proof || []),
                                            ].filter(Boolean);
                                            if (imgs.length === 0) return null;
                                            return (
                                                <div className="mt-2.5 flex flex-wrap gap-2">
                                                    {imgs.slice(0, 4).map((url, idx) => (
                                                        <button
                                                            key={idx}
                                                            type="button"
                                                            onClick={() => setZoomedProofUrl(url)}
                                                            className="relative w-14 h-12 rounded border overflow-hidden group cursor-pointer"
                                                            style={{ borderColor: 'var(--border)' }}
                                                        >
                                                            {/* eslint-disable-next-line @next/next/no-img-element */}
                                                            <img
                                                                src={getImageUrl(url)}
                                                                alt={`Complaint proof ${idx + 1}`}
                                                                className="w-full h-full object-cover"
                                                            />
                                                            <span className="absolute bottom-0.5 right-0.5 p-0.5 rounded bg-black/70 text-white opacity-80 group-hover:opacity-100">
                                                                <ZoomIn size={9} />
                                                            </span>
                                                        </button>
                                                    ))}
                                                </div>
                                            );
                                        })()}
                                    </div>
                                );
                            })}
                        </div>
                    ) : (
                        <p className="text-xs py-3" style={{ color: 'var(--text-muted)' }}>
                            {t('no_active_grievances')}
                        </p>
                    )}
                </Section>
            </div>

            {/* ── Departments Table ── */}
            <Section title={`Active Departments (${departments.length})`} icon={<Users size={12} />}
                action={
                    <a href="/admin/departments"
                        className="flex items-center gap-1.5 text-xs font-semibold px-3 py-1.5 rounded-lg"
                        style={{ background: 'var(--navy-light)', color: 'var(--navy)' }}>
                        <ChevronRight size={12} /> Manage
                    </a>
                }>
                {departments.length > 0 ? (
                    <div className="overflow-x-auto rounded-lg overflow-hidden">
                        <table className="gov-table">
                            <thead>
                                <tr>
                                    <th>Code</th>
                                    <th>Department Name</th>
                                    <th>Contact</th>
                                    <th>Status</th>
                                </tr>
                            </thead>
                            <tbody>
                                {departments.map(dept => (
                                    <tr key={dept.id}>
                                        <td className="muted font-mono">{dept.code}</td>
                                        <td className="font-semibold">{dept.name}</td>
                                        <td className="muted">{dept.contact_email || '—'}</td>
                                        <td>
                                            <span className="badge badge-resolved">
                                                <span className="badge-dot" /> Active
                                            </span>
                                        </td>
                                    </tr>
                                ))}
                            </tbody>
                        </table>
                    </div>
                ) : (
                    <p className="text-sm py-4" style={{ color: 'var(--text-muted)' }}>
                        No department data available.
                    </p>
                )}
            </Section>
            {/* ── Management Shortcuts ── */}
            <div className="grid grid-cols-1 sm:grid-cols-3 gap-4 mb-6">
                {[
                    {
                        href: '/admin/officers',
                        title: t('officers_mgmt_title'),
                        desc: t('officers_mgmt_sub'),
                        icon: <Users size={20} />,
                        color: 'var(--navy)',
                        bg: 'var(--navy-light)',
                    },
                    {
                        href: '/admin/departments',
                        title: t('departments_mgmt_title'),
                        desc: t('departments_mgmt_sub'),
                        icon: <TrendingUp size={20} />,
                        color: 'var(--text-green)',
                        bg: 'var(--india-green-light)',
                    },
                    {
                        href: '/notifications',
                        title: t('notification_settings'),
                        desc: t('preferences_delivery_logs'),
                        icon: <Settings size={20} />,
                        color: 'var(--text-saffron)',
                        bg: 'var(--saffron-light)',
                    },
                ].map(card => (
                    <Link key={card.href} href={card.href}
                        className="gov-card p-5 flex items-center gap-4 hover:shadow-lg transition-shadow group">
                        <div className="w-12 h-12 rounded-xl flex items-center justify-center shrink-0"
                            style={{ background: card.bg, color: card.color }}>
                            {card.icon}
                        </div>
                        <div className="flex-1 min-w-0">
                            <div className="font-bold text-sm" style={{ color: 'var(--navy)' }}>
                                {card.title}
                            </div>
                            <div className="text-xs mt-0.5" style={{ color: 'var(--text-muted)' }}>
                                {card.desc}
                            </div>
                        </div>
                        <ChevronRight size={16} style={{ color: 'var(--text-muted)' }}
                            className="shrink-0 group-hover:translate-x-0.5 transition-transform" />
                    </Link>
                ))}
            </div>

            {/* ── AI Model Health + Override Stats ── */}
            {(modelHealth || overrideStats) && (
                <div className="grid md:grid-cols-2 gap-6">

                    {modelHealth && (
                        <Section title="AI Model Health" icon={<Cpu size={12} />}>
                            <div className="space-y-3">
                                {[
                                    { name: 'DistilBERT (Classification)', key: 'distilbert', compKey: 'classifier' },
                                    { name: 'SBERT (Similarity)',          key: 'sbert', compKey: 'sbert' },
                                    { name: 'YOLOv8 (Image Analysis)',     key: 'yolo', compKey: 'yolo' },
                                ].map(m => (
                                    <div key={m.key} className="flex items-center justify-between py-2 border-b last:border-0"
                                        style={{ borderColor: 'var(--border)' }}>
                                        <span className="text-sm font-medium" style={{ color: 'var(--text-primary)' }}>{m.name}</span>
                                        <ModelBadge available={Boolean(modelHealth[m.key] ?? modelHealth.models?.[m.key] ?? modelHealth[m.key + '_available'] ?? modelHealth.components?.[m.compKey])} />
                                    </div>
                                ))}
                                <div className="flex justify-between text-xs pt-2" style={{ color: 'var(--text-muted)' }}>
                                    <span>Total Inferences: {modelHealth.total_inferences}</span>
                                    <span>Avg Latency: {modelHealth.avg_latency_ms}ms</span>
                                </div>
                                {modelHealth.fallback_rate > 0 && (
                                    <div className="gov-alert warning text-xs">
                                        <AlertTriangle size={13} />
                                        Fallback rate: {(modelHealth.fallback_rate * 100).toFixed(1)}%
                                    </div>
                                )}
                            </div>
                        </Section>
                    )}

                    {overrideStats && (
                        <Section title="AI Suggestion Accuracy" icon={<ShieldCheck size={12} />}>
                            <div className="grid grid-cols-2 gap-3 mb-4">
                                {[
                                    { label: 'Total',     val: overrideStats.total_suggestions, color: 'var(--navy)' },
                                    { label: 'Accepted',  val: overrideStats.accepted,           color: 'var(--india-green)' },
                                    { label: 'Overridden',val: overrideStats.overridden,         color: 'var(--saffron-dark)' },
                                    { label: 'Pending',   val: overrideStats.pending,            color: 'var(--text-muted)' },
                                ].map(s => (
                                    <div key={s.label} className="gov-card p-3 text-center">
                                        <div className="text-xl font-bold" style={{ color: s.color }}>{s.val}</div>
                                        <div className="metric-label">{s.label}</div>
                                    </div>
                                ))}
                            </div>
                            <div className="flex items-center gap-1.5 text-xs" style={{ color: 'var(--text-muted)' }}>
                                <RefreshCw size={11} />
                                Override rate: {Number(overrideStats.override_rate ?? 0).toFixed(1)}%
                            </div>
                        </Section>
                    )}
                </div>
            )}

            {zoomedProofUrl && (
                <div
                    className="fixed inset-0 z-[60] bg-black/85 flex items-center justify-center p-6"
                    onClick={() => setZoomedProofUrl(null)}
                >
                    <div className="max-w-3xl w-full space-y-2" onClick={(e) => e.stopPropagation()}>
                        <div className="flex justify-end">
                            <button
                                type="button"
                                onClick={() => setZoomedProofUrl(null)}
                                className="p-1.5 rounded bg-white/15 text-white hover:bg-white/25 cursor-pointer"
                            >
                                <X size={16} />
                            </button>
                        </div>
                        {/* eslint-disable-next-line @next/next/no-img-element */}
                        <img
                            src={getImageUrl(zoomedProofUrl)}
                            alt="Complaint evidence"
                            className="w-full max-h-[78vh] object-contain rounded-lg border border-white/20 bg-black"
                        />
                    </div>
                </div>
            )}
        </div>
    );
}
