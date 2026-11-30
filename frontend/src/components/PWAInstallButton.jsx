'use client';

import { useState } from 'react';
import { Download, Smartphone, X, Share } from 'lucide-react';
import { usePWAInstall } from '@/hooks/usePWAInstall';
import { useLanguage } from '@/lib/i18n';

export default function PWAInstallButton({ compact = false }) {
    const { isInstallable, isInstalled, isIOS, install } = usePWAInstall();
    const { t } = useLanguage();
    const [showGuide, setShowGuide] = useState(false);

    if (isInstalled) {
        return null;
    }

    if (isInstallable) {
        return (
            <button
                type="button"
                onClick={install}
                className={`inline-flex items-center justify-center gap-1.5 rounded-lg font-semibold transition-colors cursor-pointer whitespace-nowrap shrink-0 ${
                    compact ? 'px-3 py-2 text-xs w-full' : 'px-3 py-1.5 text-xs'
                }`}
                style={{
                    background: 'var(--navy)',
                    color: 'var(--primary-ink)',
                }}
                aria-label={t('install_app')}
            >
                <Download size={14} />
                <span>{t('install_app')}</span>
            </button>
        );
    }

    if (isIOS) {
        return (
            <>
                <button
                    type="button"
                    onClick={() => setShowGuide(true)}
                    className={`inline-flex items-center justify-center gap-1.5 rounded-lg border font-medium transition-colors cursor-pointer whitespace-nowrap shrink-0 ${
                        compact ? 'px-3 py-2 text-xs w-full' : 'px-3 py-1.5 text-xs'
                    }`}
                    style={{
                        borderColor: 'var(--border-mid)',
                        background: 'var(--bg-card)',
                        color: 'var(--text-primary)',
                    }}
                >
                    <Smartphone size={14} style={{ color: 'var(--navy)' }} />
                    <span>{t('install_ios')}</span>
                </button>

                {showGuide && (
                    <div
                        className="fixed inset-0 z-[100] flex items-center justify-center p-4"
                        style={{ background: 'rgba(0, 0, 0, 0.65)', backdropFilter: 'blur(4px)' }}
                        role="dialog"
                        aria-modal="true"
                        aria-label={t('install_ios_title')}
                    >
                        <div
                            className="w-full max-w-sm rounded-2xl border p-5 shadow-2xl"
                            style={{ background: 'var(--bg-card)', borderColor: 'var(--border-mid)' }}
                        >
                            <div className="flex items-center justify-between mb-3">
                                <h3 className="text-base font-bold" style={{ color: 'var(--navy)' }}>
                                    {t('install_ios_title')}
                                </h3>
                                <button
                                    type="button"
                                    onClick={() => setShowGuide(false)}
                                    className="p-2 rounded-lg cursor-pointer"
                                    style={{ color: 'var(--text-muted)' }}
                                    aria-label={t('close')}
                                >
                                    <X size={16} />
                                </button>
                            </div>
                            <ol className="space-y-2.5 text-xs leading-relaxed" style={{ color: 'var(--text-secondary)' }}>
                                <li className="flex items-start gap-2">
                                    <span className="font-bold tabular-nums" style={{ color: 'var(--navy)' }}>1.</span>
                                    <span className="inline-flex items-center gap-1 flex-wrap">
                                        {t('install_ios_step_1')} <Share size={12} style={{ color: 'var(--navy)' }} />
                                    </span>
                                </li>
                                <li className="flex items-start gap-2">
                                    <span className="font-bold tabular-nums" style={{ color: 'var(--navy)' }}>2.</span>
                                    <span>{t('install_ios_step_2')}</span>
                                </li>
                            </ol>
                            <button
                                type="button"
                                onClick={() => setShowGuide(false)}
                                className="btn-primary w-full justify-center mt-4 py-2.5 text-xs"
                            >
                                {t('close')}
                            </button>
                        </div>
                    </div>
                )}
            </>
        );
    }

    return null;
}
