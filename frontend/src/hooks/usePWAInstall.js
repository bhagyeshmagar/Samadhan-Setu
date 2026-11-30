'use client';

import { useEffect, useState, useCallback, useSyncExternalStore } from 'react';

const emptySubscribe = () => () => { };
const getStandaloneSnapshot = () =>
    window.matchMedia('(display-mode: standalone)').matches ||
    window.navigator.standalone === true;
const getIOSSnapshot = () => /iphone|ipad|ipod/.test(window.navigator.userAgent.toLowerCase());

export function usePWAInstall() {
    const [deferredPrompt, setDeferredPrompt] = useState(null);
    const [installedByEvent, setInstalledByEvent] = useState(false);

    const isStandalone = useSyncExternalStore(emptySubscribe, getStandaloneSnapshot, () => false);
    const isIOS = useSyncExternalStore(emptySubscribe, getIOSSnapshot, () => false);

    useEffect(() => {
        if (typeof window === 'undefined') return;

        const handleBeforeInstallPrompt = (e) => {
            e.preventDefault();
            setDeferredPrompt(e);
        };

        const handleAppInstalled = () => {
            setInstalledByEvent(true);
            setDeferredPrompt(null);
        };

        window.addEventListener('beforeinstallprompt', handleBeforeInstallPrompt);
        window.addEventListener('appinstalled', handleAppInstalled);

        return () => {
            window.removeEventListener('beforeinstallprompt', handleBeforeInstallPrompt);
            window.removeEventListener('appinstalled', handleAppInstalled);
        };
    }, []);

    const install = useCallback(async () => {
        if (!deferredPrompt) return false;
        await deferredPrompt.prompt();
        const { outcome } = await deferredPrompt.userChoice;
        if (outcome === 'accepted') {
            setInstalledByEvent(true);
            setDeferredPrompt(null);
            return true;
        }
        return false;
    }, [deferredPrompt]);

    return {
        isInstallable: Boolean(deferredPrompt),
        isInstalled: installedByEvent || isStandalone,
        isIOS,
        install,
    };
}
