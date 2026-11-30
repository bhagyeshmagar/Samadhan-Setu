'use client';

import Link from 'next/link';
import { usePathname } from 'next/navigation';
import {
    Home,
    FilePlus2,
    ClipboardList,
    Users,
    Shield,
    BarChart3,
    MapPin,
    Bell,
    Briefcase,
    Scale,
    LogIn,
} from 'lucide-react';
import { useAuth } from '@/lib/auth';
import { useLanguage } from '@/lib/i18n';

const ROLE_TABS = {
    guest: [
        { href: '/', key: 'home', Icon: Home },
        { href: '/citizen/community', key: 'community', Icon: Users },
        { href: '/login', key: 'login', Icon: LogIn },
    ],
    citizen: [
        { href: '/', key: 'home', Icon: Home },
        { href: '/citizen/lodge', key: 'lodge_short', Icon: FilePlus2 },
        { href: '/citizen/track', key: 'track_short', Icon: ClipboardList },
        { href: '/citizen/community', key: 'community', Icon: Users },
        { href: '/notifications', key: 'alerts_short', Icon: Bell },
    ],
    nodal_officer: [
        { href: '/nodal-dashboard', key: 'nodal_short', Icon: Briefcase },
        { href: '/department/map', key: 'ward_map', Icon: MapPin },
        { href: '/notifications', key: 'alerts_short', Icon: Bell },
        { href: '/', key: 'home', Icon: Home },
    ],
    officer: [
        { href: '/nodal-dashboard', key: 'nodal_short', Icon: Briefcase },
        { href: '/department/map', key: 'ward_map', Icon: MapPin },
        { href: '/notifications', key: 'alerts_short', Icon: Bell },
        { href: '/', key: 'home', Icon: Home },
    ],
    inspection_officer: [
        { href: '/inspection-dashboard', key: 'inspect_short', Icon: ClipboardList },
        { href: '/notifications', key: 'alerts_short', Icon: Bell },
        { href: '/', key: 'home', Icon: Home },
    ],
    team_lead: [
        { href: '/team-dashboard', key: 'tasks_short', Icon: Briefcase },
        { href: '/notifications', key: 'alerts_short', Icon: Bell },
        { href: '/', key: 'home', Icon: Home },
    ],
    supervisor: [
        { href: '/supervisor', key: 'appeals_short', Icon: Scale },
        { href: '/department/map', key: 'ward_map', Icon: MapPin },
        { href: '/notifications', key: 'alerts_short', Icon: Bell },
        { href: '/', key: 'home', Icon: Home },
    ],
    admin: [
        { href: '/admin', key: 'oversight', Icon: Shield },
        { href: '/admin/analytics', key: 'analytics', Icon: BarChart3 },
        { href: '/admin/officers', key: 'officers', Icon: Users },
        { href: '/notifications', key: 'alerts_short', Icon: Bell },
    ],
    super_admin: [
        { href: '/admin', key: 'oversight', Icon: Shield },
        { href: '/admin/analytics', key: 'analytics', Icon: BarChart3 },
        { href: '/admin/officers', key: 'officers', Icon: Users },
        { href: '/notifications', key: 'alerts_short', Icon: Bell },
    ],
};

export default function MobileBottomNav() {
    const { user } = useAuth();
    const { t } = useLanguage();
    const pathname = usePathname();

    const tabs = user ? ROLE_TABS[user.role] || ROLE_TABS.citizen : ROLE_TABS.guest;

    const isActive = (href) => {
        if (href === '/') return pathname === '/';
        return pathname === href || pathname.startsWith(`${href}/`);
    };

    return (
        <nav
            aria-label="Mobile quick navigation"
            className="md:hidden fixed bottom-0 left-0 right-0 z-40 border-t"
            style={{
                background: 'var(--bg-header)',
                borderColor: 'var(--nav-border)',
                paddingBottom: 'env(safe-area-inset-bottom, 0px)',
            }}
        >
            <div
                className="grid items-center h-14 max-w-lg mx-auto"
                style={{ gridTemplateColumns: `repeat(${tabs.length}, minmax(0, 1fr))` }}
            >
                {tabs.map(({ href, key, Icon }) => {
                    const active = isActive(href);
                    return (
                        <Link
                            key={href}
                            href={href}
                            className="flex flex-col items-center justify-center min-h-[44px] px-1 transition-colors"
                            style={{
                                color: active ? 'var(--navy)' : 'var(--text-muted)',
                            }}
                            aria-current={active ? 'page' : undefined}
                        >
                            <Icon size={19} strokeWidth={active ? 2.4 : 1.9} />
                            <span className="text-[10px] font-semibold tracking-tight mt-0.5 truncate max-w-full">
                                {t(key)}
                            </span>
                        </Link>
                    );
                })}
            </div>
        </nav>
    );
}
