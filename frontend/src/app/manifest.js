export default function manifest() {
    return {
        id: '/',
        name: 'Samadhan Setu — Civic Grievance Portal',
        short_name: 'SamadhanSetu',
        description:
            'File, track, and resolve civic grievances with live GPS geotagging and AI routing in English, Hindi, and Marathi.',
        start_url: '/',
        scope: '/',
        display: 'standalone',
        orientation: 'portrait-primary',
        background_color: '#000000',
        theme_color: '#003580',
        categories: ['government', 'utilities', 'productivity'],
        icons: [
            {
                src: '/pwa-192x192.png',
                sizes: '192x192',
                type: 'image/png',
                purpose: 'any',
            },
            {
                src: '/pwa-512x512.png',
                sizes: '512x512',
                type: 'image/png',
                purpose: 'any',
            },
            {
                src: '/pwa-maskable-512x512.png',
                sizes: '512x512',
                type: 'image/png',
                purpose: 'maskable',
            },
        ],
    };
}
