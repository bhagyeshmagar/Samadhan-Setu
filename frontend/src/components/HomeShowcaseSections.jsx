'use client';

import { useSyncExternalStore } from 'react';
import Link from 'next/link';
import {
    Camera,
    Sparkles,
    ShieldCheck,
    BellRing,
    CheckCircle2,
    Smartphone,
    Download,
    MapPin,
    Activity,
    Users,
    ArrowRight,
} from 'lucide-react';
import { useLanguage } from '@/lib/i18n';
import { usePWAInstall } from '@/hooks/usePWAInstall';
import QRCodeSvg from '@/components/QRCodeSvg';

const ANDROID_APK_URL = process.env.NEXT_PUBLIC_ANDROID_APK_URL || '';
const DEFAULT_LAUNCH_URL = 'https://samadhansetu.in/citizen/lodge';
const noopSubscribe = () => () => {};

function getClientLaunchUrl() {
    if (ANDROID_APK_URL) return ANDROID_APK_URL;
    if (typeof window !== 'undefined') return `${window.location.origin}/citizen/lodge`;
    return DEFAULT_LAUNCH_URL;
}

export default function HomeShowcaseSections() {
    const { t } = useLanguage();
    const { isInstallable, install } = usePWAInstall();
    const appLaunchUrl = useSyncExternalStore(
        noopSubscribe,
        getClientLaunchUrl,
        () => ANDROID_APK_URL || DEFAULT_LAUNCH_URL,
    );

    const orbitalNodes = [
        {
            src: '/images/about/node-camera.jpg',
            alt: t('about_node_camera'),
            style: { top: '-12px', left: '20%' },
        },
        {
            src: '/images/about/node-ai.jpg',
            alt: t('about_node_ai'),
            style: { top: '16%', left: '2%' },
        },
        {
            src: '/images/about/node-field.jpg',
            alt: t('about_node_field'),
            style: { bottom: '18%', left: '2%' },
        },
        {
            src: '/images/about/node-community.jpg',
            alt: t('about_node_community'),
            style: { bottom: '-12px', left: '20%' },
        },
    ];

    const journeySteps = [
        {
            num: '1',
            icon: Camera,
            title: t('journey_step1_title'),
            desc: t('journey_step1_desc'),
        },
        {
            num: '2',
            icon: Sparkles,
            title: t('journey_step2_title'),
            desc: t('journey_step2_desc'),
        },
        {
            num: '3',
            icon: ShieldCheck,
            title: t('journey_step3_title'),
            desc: t('journey_step3_desc'),
        },
        {
            num: '4',
            icon: BellRing,
            title: t('journey_step4_title'),
            desc: t('journey_step4_desc'),
        },
    ];

    const phoneCallouts = [
        { icon: Camera, label: t('app_orbit_1'), accent: 'var(--navy)' },
        { icon: MapPin, label: t('app_orbit_2'), accent: 'var(--india-green)' },
        { icon: Sparkles, label: t('app_orbit_3'), accent: 'var(--saffron)' },
        { icon: BellRing, label: t('app_orbit_4'), accent: 'var(--navy)' },
        { icon: Users, label: t('app_orbit_5'), accent: 'var(--india-green)' },
    ];

    const appChecklist = [
        t('app_check_1'),
        t('app_check_2'),
        t('app_check_3'),
        t('app_check_4'),
        t('app_check_5'),
    ];

    return (
        <>
            {/* 1. About Samadhan Setu — Orbital Civic Showcase */}
            <section
                id="about"
                className="py-14 md:py-20 px-4 md:px-8"
                style={{
                    background: 'var(--bg-section)',
                    borderTop: '1px solid var(--border)',
                    borderBottom: '1px solid var(--border)',
                }}
            >
                <div className="max-w-[1400px] mx-auto grid lg:grid-cols-12 gap-12 lg:gap-10 items-center">
                    {/* Left: Circular Civic Hero + Orbital Arc Nodes */}
                    <div className="lg:col-span-6 flex items-center justify-center">
                        <div className="relative w-[300px] h-[300px] sm:w-[390px] sm:h-[390px] md:w-[430px] md:h-[430px] flex items-center justify-center">
                            {/* Subtle orbital SVG arc along left side */}
                            <svg
                                viewBox="0 0 430 430"
                                className="absolute inset-0 w-full h-full pointer-events-none"
                                aria-hidden="true"
                            >
                                <path
                                    d="M 155 24 A 196 196 0 0 0 155 406"
                                    fill="none"
                                    stroke="var(--border-strong)"
                                    strokeWidth="1.5"
                                    strokeDasharray="4 4"
                                />
                                <path
                                    d="M 155 24 L 185 24 L 185 52"
                                    fill="none"
                                    stroke="var(--border-strong)"
                                    strokeWidth="1.5"
                                />
                                <path
                                    d="M 155 406 L 185 406 L 185 378"
                                    fill="none"
                                    stroke="var(--border-strong)"
                                    strokeWidth="1.5"
                                />
                            </svg>

                            {/* Main circular civic centerpiece */}
                            <div
                                className="relative w-[220px] h-[220px] sm:w-[290px] sm:h-[290px] md:w-[316px] md:h-[316px] rounded-full overflow-hidden shadow-lg translate-x-6 sm:translate-x-8"
                                style={{
                                    border: '6px solid var(--bg-card)',
                                    boxShadow: '0 16px 40px rgba(0, 0, 0, 0.14)',
                                }}
                            >
                                <img
                                    src="/images/about/civic-hub.jpg"
                                    alt={t('about_heading')}
                                    className="w-full h-full object-cover"
                                    loading="lazy"
                                />
                            </div>

                            {/* 4 Orbital circular satellite thumbnails */}
                            {orbitalNodes.map((node) => (
                                <div
                                    key={node.src}
                                    title={node.alt}
                                    className="absolute w-14 h-14 sm:w-16 sm:h-16 md:w-[70px] md:h-[70px] rounded-full overflow-hidden shadow-md transition-transform duration-200 hover:scale-105"
                                    style={{
                                        ...node.style,
                                        border: '3px solid var(--navy)',
                                        background: 'var(--bg-card)',
                                    }}
                                >
                                    <img
                                        src={node.src}
                                        alt={node.alt}
                                        className="w-full h-full object-cover"
                                        loading="lazy"
                                    />
                                </div>
                            ))}
                        </div>
                    </div>

                    {/* Right: Institutional Mission & Capabilities Copy */}
                    <div className="lg:col-span-6 space-y-5">
                        <div className="flex items-center gap-3">
                            <span
                                className="w-10 h-10 rounded-xl flex items-center justify-center shrink-0 border"
                                style={{
                                    background: 'var(--navy-light)',
                                    borderColor: 'var(--border-mid)',
                                }}
                                aria-hidden="true"
                            >
                                <svg width="24" height="24" viewBox="0 0 36 36" fill="none">
                                    <path d="M6 25C10 16 26 16 30 25" style={{ stroke: 'var(--emblem-arch)' }} strokeWidth="2.8" strokeLinecap="round" />
                                    <path d="M5 24H31" style={{ stroke: 'var(--navy)' }} strokeWidth="2" strokeLinecap="round" />
                                    <circle cx="18" cy="11" r="3" style={{ fill: 'var(--india-green)' }} />
                                </svg>
                            </span>
                            <h2
                                className="text-2xl md:text-3xl font-bold tracking-tight"
                                style={{ color: 'var(--navy)', textWrap: 'balance' }}
                            >
                                {t('about_heading')}
                            </h2>
                        </div>

                        <p
                            className="text-base md:text-lg font-semibold leading-snug"
                            style={{ color: 'var(--text-primary)' }}
                        >
                            {t('about_subheading')}
                        </p>

                        <p
                            className="text-sm md:text-base leading-relaxed"
                            style={{ color: 'var(--text-secondary)' }}
                        >
                            {t('about_body_1')}
                        </p>

                        <p
                            className="text-sm md:text-base leading-relaxed"
                            style={{ color: 'var(--text-secondary)' }}
                        >
                            {t('about_body_2')}
                        </p>

                        <div
                            className="pt-4 border-t grid sm:grid-cols-3 gap-4"
                            style={{ borderColor: 'var(--border)' }}
                        >
                            <div>
                                <div className="text-sm font-bold" style={{ color: 'var(--navy)' }}>
                                    {t('about_pillar_1_title')}
                                </div>
                                <div className="text-xs mt-0.5" style={{ color: 'var(--text-muted)' }}>
                                    {t('about_pillar_1_desc')}
                                </div>
                            </div>
                            <div>
                                <div className="text-sm font-bold" style={{ color: 'var(--navy)' }}>
                                    {t('about_pillar_2_title')}
                                </div>
                                <div className="text-xs mt-0.5" style={{ color: 'var(--text-muted)' }}>
                                    {t('about_pillar_2_desc')}
                                </div>
                            </div>
                            <div>
                                <div className="text-sm font-bold" style={{ color: 'var(--navy)' }}>
                                    {t('about_pillar_3_title')}
                                </div>
                                <div className="text-xs mt-0.5" style={{ color: 'var(--text-muted)' }}>
                                    {t('about_pillar_3_desc')}
                                </div>
                            </div>
                        </div>
                    </div>
                </div>
            </section>

            {/* 2. Citizen Grievance Journey — 4-Step Connected Cards */}
            <section
                className="py-14 md:py-18 px-4 md:px-8"
                style={{
                    background: 'var(--bg-page)',
                    borderBottom: '1px solid var(--border)',
                }}
            >
                <div className="max-w-[1400px] mx-auto">
                    <div className="text-center max-w-2xl mx-auto mb-10">
                        <h2
                            className="text-2xl md:text-3xl font-bold tracking-tight"
                            style={{ color: 'var(--navy)', textWrap: 'balance' }}
                        >
                            {t('journey_heading')}
                        </h2>
                        <p className="text-sm md:text-base mt-2" style={{ color: 'var(--text-secondary)' }}>
                            {t('journey_subheading')}
                        </p>
                    </div>

                    <div className="relative">
                        {/* Subtle desktop horizontal connector line */}
                        <div
                            className="hidden lg:block absolute top-1/2 left-[12%] right-[12%] h-px -translate-y-1/2 z-0"
                            style={{ background: 'var(--border-mid)' }}
                            aria-hidden="true"
                        />

                        <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-5 relative z-10">
                            {journeySteps.map((step) => {
                                const Icon = step.icon;
                                return (
                                    <div
                                        key={step.num}
                                        className="rounded-2xl border p-6 flex flex-col items-center text-center transition-colors"
                                        style={{
                                            background: 'var(--bg-card)',
                                            borderColor: 'var(--border)',
                                        }}
                                    >
                                        <div
                                            className="w-14 h-14 rounded-full flex items-center justify-center mb-5 shrink-0"
                                            style={{
                                                background: 'var(--navy)',
                                                color: 'var(--primary-ink)',
                                            }}
                                        >
                                            <Icon size={24} />
                                        </div>
                                        <h3
                                            className="text-base font-bold mb-2 tabular-nums"
                                            style={{ color: 'var(--text-primary)' }}
                                        >
                                            {step.num}. {step.title}
                                        </h3>
                                        <p
                                            className="text-xs sm:text-sm leading-relaxed"
                                            style={{ color: 'var(--text-secondary)' }}
                                        >
                                            {step.desc}
                                        </p>
                                    </div>
                                );
                            })}
                        </div>
                    </div>
                </div>
            </section>

            {/* 3. Get the Samadhan Setu Mobile App Showcase & QR Download */}
            <section
                id="mobile-app"
                className="py-14 md:py-20 px-4 md:px-8"
                style={{
                    background: 'var(--bg-section)',
                    borderBottom: '1px solid var(--border)',
                }}
            >
                <div className="max-w-[1400px] mx-auto grid lg:grid-cols-12 gap-10 items-center">
                    {/* Left: Branded Phone Mockup + Orbital Capability Callouts */}
                    <div className="lg:col-span-5 flex flex-col sm:flex-row items-center justify-center gap-6">
                        {/* Sleek Android Phone Frame */}
                        <div
                            className="w-[218px] rounded-[30px] p-2.5 border-2 shadow-xl shrink-0"
                            style={{
                                background: '#131314',
                                borderColor: '#2D2F31',
                            }}
                        >
                            <div
                                className="rounded-[22px] overflow-hidden border p-4 flex flex-col justify-between min-h-[372px]"
                                style={{
                                    background: 'var(--bg-card)',
                                    borderColor: 'var(--border)',
                                }}
                            >
                                {/* Top status bar */}
                                <div>
                                    <div className="flex items-center justify-between text-[10px] font-mono tabular-nums mb-4" style={{ color: 'var(--text-muted)' }}>
                                        <span>09:41</span>
                                        <span className="w-12 h-1.5 rounded-full" style={{ background: 'var(--border-mid)' }} />
                                        <span>5G · GPS</span>
                                    </div>

                                    <div className="text-center space-y-2 mb-5">
                                        <div
                                            className="w-11 h-11 rounded-xl mx-auto flex items-center justify-center border"
                                            style={{
                                                background: 'var(--navy-light)',
                                                borderColor: 'var(--border-mid)',
                                            }}
                                        >
                                            <svg width="24" height="24" viewBox="0 0 36 36" fill="none" aria-hidden="true">
                                                <path d="M6 25C10 16 26 16 30 25" style={{ stroke: 'var(--emblem-arch)' }} strokeWidth="2.8" strokeLinecap="round" />
                                                <path d="M5 24H31" style={{ stroke: 'var(--navy)' }} strokeWidth="2" strokeLinecap="round" />
                                                <circle cx="18" cy="11" r="3" style={{ fill: 'var(--india-green)' }} />
                                            </svg>
                                        </div>
                                        <div className="text-sm font-bold" style={{ color: 'var(--navy)' }}>
                                            {t('app_name')}
                                        </div>
                                        <div className="text-[11px]" style={{ color: 'var(--text-secondary)' }}>
                                            {t('app_mockup_sub')}
                                        </div>
                                    </div>

                                    {/* Mini live GPS + Camera preview card */}
                                    <div
                                        className="rounded-xl border p-3 space-y-2"
                                        style={{
                                            background: 'var(--bg-section)',
                                            borderColor: 'var(--border)',
                                        }}
                                    >
                                        <div className="flex items-center gap-1.5 text-[11px] font-semibold" style={{ color: 'var(--text-primary)' }}>
                                            <Camera size={13} style={{ color: 'var(--navy)' }} />
                                            <span>{t('app_mockup_camera')}</span>
                                        </div>
                                        <div className="text-[10px] font-mono tabular-nums" style={{ color: 'var(--india-green)' }}>
                                            18.5204° N, 73.8567° E
                                        </div>
                                        <div className="flex items-center gap-1.5 text-[10px]" style={{ color: 'var(--text-muted)' }}>
                                            <Activity size={11} />
                                            <span>{t('app_mockup_stamp')}</span>
                                        </div>
                                    </div>
                                </div>

                                <div
                                    className="mt-4 pt-3 border-t text-center text-[10px] font-medium"
                                    style={{ borderColor: 'var(--border)', color: 'var(--text-muted)' }}
                                >
                                    {t('app_mockup_footer')}
                                </div>
                            </div>
                        </div>

                        {/* Vertical Curved Orbital Capability Nodes */}
                        <div className="flex flex-col gap-3 w-full max-w-[230px]">
                            {phoneCallouts.map((item, idx) => {
                                const Icon = item.icon;
                                const offsetClass =
                                    idx === 0 || idx === 4
                                        ? 'sm:translate-x-0'
                                        : idx === 1 || idx === 3
                                            ? 'sm:translate-x-3'
                                            : 'sm:translate-x-5';
                                return (
                                    <div
                                        key={item.label}
                                        className={`flex items-center gap-3 rounded-xl border px-3 py-2.5 transition-transform ${offsetClass}`}
                                        style={{
                                            background: 'var(--bg-card)',
                                            borderColor: 'var(--border)',
                                        }}
                                    >
                                        <span
                                            className="w-8 h-8 rounded-full flex items-center justify-center shrink-0"
                                            style={{
                                                background: 'var(--navy-light)',
                                                color: item.accent,
                                            }}
                                        >
                                            <Icon size={15} />
                                        </span>
                                        <span
                                            className="text-xs font-semibold leading-snug"
                                            style={{ color: 'var(--text-primary)' }}
                                        >
                                            {item.label}
                                        </span>
                                    </div>
                                );
                            })}
                        </div>
                    </div>

                    {/* Center: 5-Item Capability Checklist */}
                    <div className="lg:col-span-4 space-y-5">
                        <div>
                            <h2
                                className="text-2xl font-bold tracking-tight"
                                style={{ color: 'var(--navy)', textWrap: 'balance' }}
                            >
                                {t('app_showcase_title')}
                            </h2>
                            <p className="text-sm mt-1.5 leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
                                {t('app_showcase_sub')}
                            </p>
                        </div>

                        <ul className="space-y-3.5">
                            {appChecklist.map((point) => (
                                <li key={point} className="flex items-start gap-3">
                                    <CheckCircle2
                                        size={19}
                                        className="shrink-0 mt-0.5"
                                        style={{ color: 'var(--india-green)' }}
                                    />
                                    <span
                                        className="text-sm font-medium leading-snug"
                                        style={{ color: 'var(--text-primary)' }}
                                    >
                                        {point}
                                    </span>
                                </li>
                            ))}
                        </ul>
                    </div>

                    {/* Right: Download Android App & Scannable QR Code Card */}
                    <div className="lg:col-span-3">
                        <div
                            className="rounded-2xl border p-6 text-center space-y-4"
                            style={{
                                background: 'var(--bg-card)',
                                borderColor: 'var(--border-mid)',
                            }}
                        >
                            <div>
                                <div className="flex items-center justify-center gap-1.5 text-xs font-semibold mb-1" style={{ color: 'var(--india-green)' }}>
                                    <Smartphone size={14} />
                                    <span>{t('app_preview_status')}</span>
                                </div>
                                <h3 className="text-lg font-bold" style={{ color: 'var(--navy)' }}>
                                    {t('download_our_app')}
                                </h3>
                                <p className="text-xs mt-1 leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
                                    {t('download_our_app_sub')}
                                </p>
                            </div>

                            {/* Pure Client-Side Scannable QR Code */}
                            <div className="flex flex-col items-center gap-2 pt-1">
                                <QRCodeSvg
                                    value={appLaunchUrl}
                                    size={140}
                                    label={t('scan_qr_android')}
                                />
                                <span className="text-xs font-semibold" style={{ color: 'var(--text-primary)' }}>
                                    {t('scan_qr_android')}
                                </span>
                            </div>

                            {/* Primary Action Buttons */}
                            <div className="space-y-2 pt-1">
                                {ANDROID_APK_URL ? (
                                    <a
                                        href={ANDROID_APK_URL}
                                        download
                                        className="btn-primary w-full justify-center py-2.5 text-xs"
                                    >
                                        <Download size={14} />
                                        <span>{t('download_android_apk')}</span>
                                    </a>
                                ) : (
                                    <Link
                                        href="/citizen/lodge"
                                        className="btn-primary w-full justify-center py-2.5 text-xs"
                                    >
                                        <Smartphone size={14} />
                                        <span>{t('get_android_app')}</span>
                                        <ArrowRight size={13} />
                                    </Link>
                                )}

                                {isInstallable && (
                                    <button
                                        type="button"
                                        onClick={install}
                                        className="btn-outline w-full justify-center py-2 text-xs"
                                    >
                                        <Download size={13} />
                                        <span>{t('install_app')}</span>
                                    </button>
                                )}
                            </div>

                            <p className="text-[11px]" style={{ color: 'var(--text-muted)' }}>
                                {t('android_security_note')}
                            </p>
                        </div>
                    </div>
                </div>
            </section>
        </>
    );
}
