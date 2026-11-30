'use client';

import { useState, useEffect, useCallback, useRef } from 'react';

/**
 * useGeolocation — Automatic geolocation permission & coordinate capture hook.
 *
 * - Inspects navigator.permissions ('geolocation') on mount when supported.
 * - Automatically acquires GPS coordinates when autoRequest is enabled.
 * - Exposes requestLocation() returning a Promise<{ lat, lng, accuracy } | null>
 *   so form submission can perform a bounded last-chance GPS lock without ever
 *   blocking manual address submission when permission is denied.
 */
export function useGeolocation({ autoRequest = true, onLocationResolved } = {}) {
    const [coordinates, setCoordinates] = useState({
        lat: null,
        lng: null,
        accuracy: null,
        capturedAt: null,
    });
    const [permissionState, setPermissionState] = useState('prompt'); // 'granted' | 'prompt' | 'denied' | 'unsupported'
    const [status, setStatus] = useState('idle'); // 'idle' | 'requesting' | 'locked' | 'denied' | 'error' | 'cleared'
    const [errorMessage, setErrorMessage] = useState('');
    const inFlightRef = useRef(null);
    const onResolvedRef = useRef(onLocationResolved);

    useEffect(() => {
        onResolvedRef.current = onLocationResolved;
    }, [onLocationResolved]);

    const reverseGeocode = useCallback(async (lat, lng) => {
        try {
            const res = await fetch(
                `https://nominatim.openstreetmap.org/reverse?lat=${lat}&lon=${lng}&format=json`,
                { headers: { Accept: 'application/json' } }
            );
            if (!res.ok) return null;
            const data = await res.json();
            if (data?.address) {
                const a = data.address;
                const formatted = [
                    a.road || a.pedestrian || a.neighbourhood,
                    a.suburb || a.city_district,
                    a.city || a.town || a.village,
                    a.state,
                ]
                    .filter(Boolean)
                    .join(', ');
                return {
                    address: formatted || data.display_name || null,
                    ward: a.suburb || a.city_district || a.neighbourhood || null,
                };
            }
            return data?.display_name ? { address: data.display_name, ward: null } : null;
        } catch {
            return null;
        }
    }, []);

    const requestLocation = useCallback(
        async ({ timeoutMs = 8000, enableHighAccuracy = true, resolveAddress = true } = {}) => {
            if (typeof navigator === 'undefined' || !navigator.geolocation) {
                setPermissionState('unsupported');
                setStatus('error');
                setErrorMessage('Geolocation is not supported on this device.');
                return null;
            }

            if (inFlightRef.current) {
                return inFlightRef.current;
            }

            setStatus('requesting');
            setErrorMessage('');

            const promise = new Promise((resolve) => {
                navigator.geolocation.getCurrentPosition(
                    async (pos) => {
                        const next = {
                            lat: pos.coords.latitude,
                            lng: pos.coords.longitude,
                            accuracy:
                                typeof pos.coords.accuracy === 'number'
                                    ? Math.round(pos.coords.accuracy)
                                    : null,
                            capturedAt: new Date().toISOString(),
                        };
                        setCoordinates(next);
                        setPermissionState('granted');
                        setStatus('locked');
                        setErrorMessage('');

                        if (resolveAddress && onResolvedRef.current) {
                            const geo = await reverseGeocode(next.lat, next.lng);
                            onResolvedRef.current(next, geo);
                        }
                        resolve(next);
                    },
                    (err) => {
                        if (err?.code === 1) {
                            setPermissionState('denied');
                            setStatus('denied');
                            setErrorMessage('Location permission denied.');
                        } else if (err?.code === 3) {
                            setStatus('error');
                            setErrorMessage('GPS signal timed out.');
                        } else {
                            setStatus('error');
                            setErrorMessage('Unable to detect location.');
                        }
                        resolve(null);
                    },
                    {
                        enableHighAccuracy,
                        timeout: timeoutMs,
                        maximumAge: 15000,
                    }
                );
            }).finally(() => {
                inFlightRef.current = null;
            });

            inFlightRef.current = promise;
            return promise;
        },
        [reverseGeocode]
    );

    const clearLocation = useCallback(() => {
        setCoordinates({ lat: null, lng: null, accuracy: null, capturedAt: null });
        setStatus('cleared');
        setErrorMessage('');
    }, []);

    useEffect(() => {
        let cancelled = false;
        let permStatus = null;

        const init = async () => {
            await Promise.resolve();
            if (cancelled) return;

            if (typeof navigator === 'undefined' || !navigator.geolocation) {
                setPermissionState('unsupported');
                return;
            }

            if (navigator.permissions?.query) {
                try {
                    permStatus = await navigator.permissions.query({ name: 'geolocation' });
                    if (cancelled) return;
                    setPermissionState(permStatus.state);

                    permStatus.onchange = () => {
                        if (!cancelled) {
                            setPermissionState(permStatus.state);
                            if (permStatus.state === 'denied') {
                                setStatus('denied');
                            }
                        }
                    };

                    if (permStatus.state === 'denied') {
                        setStatus('denied');
                        return;
                    }
                } catch {
                    // Permissions API may not support 'geolocation' on Safari
                }
            }

            if (autoRequest && !cancelled) {
                requestLocation({ timeoutMs: 8000, enableHighAccuracy: true, resolveAddress: true });
            }
        };

        init();

        return () => {
            cancelled = true;
            if (permStatus) permStatus.onchange = null;
        };
    }, [autoRequest, requestLocation]);

    return {
        coordinates,
        hasCoordinates: coordinates.lat != null && coordinates.lng != null,
        permissionState,
        status,
        loading: status === 'requesting',
        errorMessage,
        requestLocation,
        clearLocation,
    };
}
