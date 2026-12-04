'use client';

import { useEffect, useRef, useState } from 'react';
import { authAPI } from '@/lib/api';
import { useLanguage } from '@/lib/i18n';

const GOOGLE_CLIENT_ID = process.env.NEXT_PUBLIC_GOOGLE_CLIENT_ID || '';

function GoogleLogoSvg() {
    return (
        <svg viewBox="0 0 48 48" className="w-4 h-4 shrink-0" aria-hidden="true">
            <path fill="#EA4335" d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z" />
            <path fill="#4285F4" d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z" />
            <path fill="#FBBC05" d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z" />
            <path fill="#34A853" d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z" />
        </svg>
    );
}

/**
 * Google Sign-In via Google Identity Services (ID Token -> FastAPI POST /api/auth/google).
 * Auto-creates Citizen accounts on first login and preserves Officer/Admin roles for existing users.
 */
export default function GoogleIdentitySignIn({ onSuccess, onError, disabled = false }) {
    const { t } = useLanguage();
    const buttonContainerRef = useRef(null);
    const onSuccessRef = useRef(onSuccess);
    const onErrorRef = useRef(onError);
    const [busy, setBusy] = useState(false);
    const [gsiReady, setGsiReady] = useState(false);
    const [setupNotice, setSetupNotice] = useState(false);

    useEffect(() => {
        onSuccessRef.current = onSuccess;
        onErrorRef.current = onError;
    }, [onSuccess, onError]);

    useEffect(() => {
        if (!GOOGLE_CLIENT_ID || typeof window === 'undefined') return;

        let cancelled = false;

        const handleCredentialResponse = async (credentialResponse) => {
            const idToken = credentialResponse?.credential;
            if (!idToken) {
                onErrorRef.current?.(t('google_signin_failed'));
                return;
            }
            setBusy(true);
            try {
                const authResult = await authAPI.googleLogin(idToken);
                await onSuccessRef.current?.(authResult);
            } catch (err) {
                onErrorRef.current?.(err?.message || t('google_signin_failed'));
            } finally {
                if (!cancelled) setBusy(false);
            }
        };

        const initGsi = () => {
            if (cancelled || !window.google?.accounts?.id) return;
            window.google.accounts.id.initialize({
                client_id: GOOGLE_CLIENT_ID,
                callback: handleCredentialResponse,
                auto_select: false,
                cancel_on_tap_outside: true,
            });
            if (buttonContainerRef.current) {
                buttonContainerRef.current.innerHTML = '';
                const width = Math.min(360, buttonContainerRef.current.offsetWidth || 320);
                window.google.accounts.id.renderButton(buttonContainerRef.current, {
                    type: 'standard',
                    theme: document.documentElement.classList.contains('dark') ? 'filled_black' : 'outline',
                    size: 'large',
                    text: 'continue_with',
                    shape: 'rectangular',
                    width,
                });
                setGsiReady(true);
            }
        };

        if (window.google?.accounts?.id) {
            initGsi();
            return () => {
                cancelled = true;
            };
        }

        const existingScript = document.getElementById('google-identity-services-sdk');
        if (existingScript) {
            existingScript.addEventListener('load', initGsi);
            return () => {
                cancelled = true;
                existingScript.removeEventListener('load', initGsi);
            };
        }

        const script = document.createElement('script');
        script.id = 'google-identity-services-sdk';
        script.src = 'https://accounts.google.com/gsi/client';
        script.async = true;
        script.defer = true;
        script.onload = initGsi;
        document.head.appendChild(script);

        return () => {
            cancelled = true;
        };
    }, [t]);

    const handleFallbackClick = () => {
        if (!GOOGLE_CLIENT_ID) {
            setSetupNotice(true);
            return;
        }
        if (window.google?.accounts?.id) {
            window.google.accounts.id.prompt();
        } else {
            onError?.(t('google_signin_failed'));
        }
    };

    return (
        <div className="space-y-2.5">
            {GOOGLE_CLIENT_ID && (
                <div
                    ref={buttonContainerRef}
                    className={`w-full flex justify-center ${busy || disabled ? 'pointer-events-none opacity-60' : ''}`}
                    style={{ minHeight: gsiReady ? 44 : 0 }}
                />
            )}

            {(!GOOGLE_CLIENT_ID || !gsiReady) && (
                <button
                    type="button"
                    onClick={handleFallbackClick}
                    disabled={disabled || busy}
                    className="w-full inline-flex items-center justify-center gap-2.5 py-2.5 px-4 rounded-lg border text-sm font-medium transition-colors cursor-pointer disabled:opacity-60 disabled:cursor-not-allowed"
                    style={{
                        background: 'var(--bg-section)',
                        borderColor: 'var(--border-mid)',
                        color: 'var(--text-primary)',
                    }}
                >
                    <GoogleLogoSvg />
                    <span>{busy ? t('authenticating') : t('continue_with_google')}</span>
                </button>
            )}

            {setupNotice && (
                <p
                    className="text-[11px] leading-relaxed rounded-lg border px-3 py-2"
                    style={{
                        background: 'var(--bg-section)',
                        borderColor: 'var(--border)',
                        color: 'var(--text-secondary)',
                    }}
                >
                    {t('google_signin_config_note')}
                </p>
            )}
        </div>
    );
}
