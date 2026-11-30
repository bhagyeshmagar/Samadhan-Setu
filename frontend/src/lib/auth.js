'use client';

import { createContext, useContext, useState, useEffect } from 'react';
import { getStoredUser, setStoredUser, setToken, removeToken, authAPI } from './api';

const AuthContext = createContext(null);

async function syncWebSession(accessToken) {
    return fetch('/api/session', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ access_token: accessToken }),
        credentials: 'same-origin',
    });
}

export function AuthProvider({ children }) {
    const [user, setUser] = useState(null);
    const [loading, setLoading] = useState(true);
    const [sessionSynced, setSessionSynced] = useState(false);

    useEffect(() => {
        let active = true;
        // Check for stored user on mount and keep Next.js session cookie in sync
        const timer = setTimeout(async () => {
            const storedUser = getStoredUser();
            const storedToken =
                typeof window !== 'undefined' ? localStorage.getItem('token') : null;

            if (storedUser && storedToken) {
                try {
                    const res = await syncWebSession(storedToken);
                    if (res.status === 401) {
                        removeToken();
                        if (active) {
                            setUser(null);
                            setSessionSynced(false);
                            setLoading(false);
                        }
                        return;
                    }
                    if (active && res.ok) {
                        setSessionSynced(true);
                    }
                } catch {
                    // Best-effort sync; keep local state if temporarily offline
                }
                if (active) {
                    setUser(storedUser);
                }
            } else if (storedUser) {
                if (active) {
                    setUser(storedUser);
                }
            }

            if (active) {
                setLoading(false);
            }
        }, 0);
        return () => {
            active = false;
            clearTimeout(timer);
        };
    }, []);

    const login = async (userData, token) => {
        const res = await syncWebSession(token);

        if (!res.ok) {
            let detail = 'Failed to establish authenticated web session';
            try {
                const errData = await res.json();
                if (errData?.detail) detail = errData.detail;
            } catch {
                // Ignore non-JSON error body
            }
            throw new Error(detail);
        }

        setUser(userData);
        setStoredUser(userData);
        setToken(token);
        setSessionSynced(true);
    };

    const logout = async () => {
        try {
            await authAPI.logout();
        } catch {
            // Ignore network errors on logout to allow clean local exit
        }
        try {
            await fetch('/api/session', {
                method: 'DELETE',
                credentials: 'same-origin',
            });
        } catch {
            // Ignore network errors on session cookie cleanup
        }
        setUser(null);
        setSessionSynced(false);
        removeToken();
    };

    return (
        <AuthContext.Provider value={{ user, login, logout, loading, sessionSynced }}>
            {children}
        </AuthContext.Provider>
    );
}

export function useAuth() {
    const context = useContext(AuthContext);
    if (!context) {
        throw new Error('useAuth must be used within an AuthProvider');
    }
    return context;
}
