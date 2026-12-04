'use client';

import { useSyncExternalStore } from 'react';
import Link from 'next/link';
import {
    Smartphone,
    ShieldCheck,
    Camera,
    MapPin,
    BellRing,
    Download,
    Activity,
    Users,
    ChevronRight,
    ArrowRight,
    Lock,
    CheckCircle2,
} from 'lucide-react';
import { useLanguage } from '@/lib/i18n';
import { usePWAInstall } from '@/hooks/usePWAInstall';
import QRCodeSvg from '@/components/QRCodeSvg';

const ANDROID_APK_URL = process.env.NEXT_PUBLIC_ANDROID_APK_URL || '';
const DEFAULT_QR_URL = 'https://samadhansetu.in/citizen/lodge';
const noopSubscribe = () => () => {};

function getClientQrUrl() {
    if (ANDROID_APK_URL) return ANDROID_APK_URL;
    if (typeof window !== 'undefined') return `${window.location.origin}/citizen/lodge`;
    return DEFAULT_QR_URL;
}

/**
 * Smartphone-Only Citizen Grievance Lodging Security Gate.
 * Citizens lodge grievances exclusively from the Samadhan Setu Android application
 * to enforce live device GPS capture and mini-map stamped camera evidence (no gallery uploads).
 * Web users retain full access to Track My Grievances, Community Feed, Appeals, Ratings, and Alerts.
 */
export default function LodgeGrievanceMobileGate() {
    const { t } = useLanguage();
    const { isInstallable, install } = usePWAInstall();
    const qrUrl = useSyncExternalStore(
        noopSubscribe,
        getClientQrUrl,
        () => ANDROID_APK_URL || DEFAULT_QR_URL,
    );

    const securityReasons = [
        {
            icon: Camera,
            title: t('mobile_gate_reason1_title'),
            desc: t('mobile_gate_reason1_desc'),
        },
        {
            icon: MapPin,
            title: t('mobile_gate_reason2_title'),
            desc: t('mobile_gate_reason2_desc'),
        },
        {
            icon: BellRing,
            title: t('mobile_gate_reason3_title'),
            desc: t('mobile_gate_reason3_desc'),
        },
    ];

    const webCapabilities = [
        t('mobile_gate_web_1'),
        t('mobile_gate_web_2'),
        t('mobile_gate_web_3'),
    ];

    return (
        <div className="max-w-5xl mx-auto py-6 space-y-6">
            {/* Breadcrumb & Header */}
            <div>
                <div className="breadcrumb mb-2">
                    <Link href="/">{t('home')}</Link>
                    <ChevronRight size={10} className="breadcrumb-sep" />
                    <span className="breadcrumb-current">{t('lodge_grievance')}</span>
                </div>
                <div className="flex items-center gap-2.5 mb-1.5">
                    <ShieldCheck size={22} style={{ color: 'var(--india-green)' }} />
                    <h1
                        className="text-2xl md:text-3xl font-bold tracking-tight"
                        style={{ color: 'var(--navy)', textWrap: 'balance' }}
                    >
                        {t('mobile_gate_title')}
                    </h1>
                </div>
                <p className="text-sm md:text-base max-w-3xl leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
                    {t('mobile_gate_subtitle')}
                </p>
            </div>

            {/* Security Policy Banner */}
            <div
                className="rounded-xl border p-4 flex items-start gap-3 text-sm"
                style={{
                    background: 'var(--bg-card)',
                    borderColor: 'var(--border-mid)',
                }}
            >
                <Lock size={18} className="shrink-0 mt-0.5" style={{ color: 'var(--navy)' }} />
                <div className="space-y-0.5">
                    <div className="font-semibold" style={{ color: 'var(--text-primary)' }}>
                        {t('mobile_gate_policy_title')}
                    </div>
                    <p className="text-xs leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
                        {t('mobile_gate_policy_desc')}
                    </p>
                </div>
            </div>

            {/* Main 2-Column Gate Layout */}
            <div className="grid lg:grid-cols-12 gap-6 items-start">
                {/* Left: Security Rationale + Web Tracking Links */}
                <div className="lg:col-span-7 space-y-5">
                    <div
                        className="rounded-2xl border p-6 space-y-5"
                        style={{ background: 'var(--bg-card)', borderColor: 'var(--border)' }}
                    >
                        <h2 className="text-base font-bold" style={{ color: 'var(--navy)' }}>
                            {t('mobile_gate_why_heading')}
                        </h2>

                        <div className="space-y-4">
                            {securityReasons.map((item) => {
                                const Icon = item.icon;
                                return (
                                    <div key={item.title} className="flex items-start gap-3.5">
                                        <span
                                            className="w-10 h-10 rounded-xl flex items-center justify-center shrink-0"
                                            style={{
                                                background: 'var(--navy-light)',
                                                color: 'var(--navy)',
                                            }}
                                        >
                                            <Icon size={18} />
                                        </span>
                                        <div>
                                            <h3 className="text-sm font-semibold" style={{ color: 'var(--text-primary)' }}>
                                                {item.title}
                                            </h3>
                                            <p className="text-xs mt-0.5 leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
                                                {item.desc}
                                            </p>
                                        </div>
                                    </div>
                                );
                            })}
                        </div>
                    </div>

                    {/* What Citizens Can Do on Web Right Now */}
                    <div
                        className="rounded-2xl border p-6 space-y-4"
                        style={{ background: 'var(--bg-card)', borderColor: 'var(--border)' }}
                    >
                        <div>
                            <h2 className="text-base font-bold" style={{ color: 'var(--navy)' }}>
                                {t('mobile_gate_web_heading')}
                            </h2>
                            <p className="text-xs mt-1" style={{ color: 'var(--text-secondary)' }}>
                                {t('mobile_gate_web_sub')}
                            </p>
                        </div>

                        <ul className="space-y-2.5">
                            {webCapabilities.map((item) => (
                                <li key={item} className="flex items-start gap-2.5 text-xs sm:text-sm" style={{ color: 'var(--text-primary)' }}>
                                    <CheckCircle2 size={16} className="shrink-0 mt-0.5" style={{ color: 'var(--india-green)' }} />
                                    <span>{item}</span>
                                </li>
                            ))}
                        </ul>

                        <div className="pt-2 flex flex-wrap gap-3">
                            <Link href="/citizen/track" className="btn-primary text-xs sm:text-sm px-5 py-2.5 whitespace-nowrap">
                                <Activity size={15} />
                                <span>{t('track_my_grievances')}</span>
                                <ArrowRight size={14} />
                            </Link>
                            <Link href="/citizen/community" className="btn-outline text-xs sm:text-sm px-5 py-2.5 whitespace-nowrap">
                                <Users size={15} />
                                <span>{t('community')}</span>
                            </Link>
                            <Link href="/notifications" className="btn-outline text-xs sm:text-sm px-5 py-2.5 whitespace-nowrap">
                                <BellRing size={15} />
                                <span>{t('notifications')}</span>
                            </Link>
                        </div>
                    </div>
                </div>

                {/* Right: Android App Download & Scannable QR Code */}
                <div className="lg:col-span-5">
                    <div
                        className="rounded-2xl border p-6 text-center space-y-5"
                        style={{
                            background: 'var(--bg-card)',
                            borderColor: 'var(--border-mid)',
                        }}
                    >
                        <div className="space-y-1.5">
                            <div
                                className="w-12 h-12 rounded-2xl mx-auto flex items-center justify-center"
                                style={{ background: 'var(--navy-light)', color: 'var(--navy)' }}
                            >
                                <Smartphone size={24} />
                            </div>
                            <h2 className="text-lg font-bold" style={{ color: 'var(--navy)' }}>
                                {t('download_our_app')}
                            </h2>
                            <p className="text-xs leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
                                {t('mobile_gate_qr_sub')}
                            </p>
                        </div>

                        <div className="flex flex-col items-center gap-2">
                            <QRCodeSvg
                                value={qrUrl}
                                size={172}
                                label={t('scan_qr_android')}
                            />
                            <span className="text-xs font-semibold" style={{ color: 'var(--text-primary)' }}>
                                {t('scan_qr_android')}
                            </span>
                        </div>

                        <div className="space-y-2.5">
                            {ANDROID_APK_URL ? (
                                <a
                                    href={ANDROID_APK_URL}
                                    download
                                    className="btn-primary w-full justify-center py-3 text-sm"
                                >
                                    <Download size={16} />
                                    <span>{t('download_android_apk')}</span>
                                </a>
                            ) : (
                                <div
                                    className="rounded-xl border p-3.5 text-left space-y-1.5"
                                    style={{
                                        background: 'var(--bg-section)',
                                        borderColor: 'var(--border)',
                                    }}
                                >
                                    <div className="text-xs font-semibold flex items-center gap-1.5" style={{ color: 'var(--navy)' }}>
                                        <Smartphone size={14} />
                                        <span>{t('android_preview_build_title')}</span>
                                    </div>
                                    <p className="text-[11px] leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
                                        {t('android_preview_build_desc')}
                                    </p>
                                </div>
                            )}

                            {isInstallable && (
                                <button
                                    type="button"
                                    onClick={install}
                                    className="btn-outline w-full justify-center py-2.5 text-xs"
                                >
                                    <Download size={14} />
                                    <span>{t('install_app')}</span>
                                </button>
                            )}
                        </div>

                        <p className="text-[11px] leading-relaxed" style={{ color: 'var(--text-muted)' }}>
                            {t('mobile_gate_footer_note')}
                        </p>
                    </div>
                </div>
            </div>
        </div>
    );
}
