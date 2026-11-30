'use client';

import { WifiOff } from 'lucide-react';
import { useOnlineStatus } from '@/hooks/useOnlineStatus';
import { useLanguage } from '@/lib/i18n';

export default function OfflineIndicator() {
    const isOnline = useOnlineStatus();
    const { t } = useLanguage();

    if (isOnline) return null;

    return (
        <div
            role="status"
            aria-live="polite"
            className="fixed bottom-20 md:bottom-4 left-4 right-4 md:right-auto z-50 flex items-center gap-2 rounded-xl border px-3.5 py-2.5 text-xs font-semibold shadow-lg"
            style={{
                background: 'var(--bg-card)',
                borderColor: 'var(--saffron)',
                color: 'var(--text-primary)',
            }}
        >
            <WifiOff size={15} style={{ color: 'var(--saffron)' }} className="shrink-0" />
            <span>{t('offline_banner')}</span>
        </div>
    );
}
