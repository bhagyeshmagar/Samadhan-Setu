'use client';

import { useMemo } from 'react';
import QRCode from 'qrcode';

/**
 * Pure client-side scannable SVG QR Code component.
 * Uses the `qrcode` matrix generator directly with zero external image requests
 * and renders crisp dark modules on a white quiet-zone plate so phone cameras
 * scan reliably in both Light and Gemini Dark themes.
 */
export default function QRCodeSvg({
    value,
    size = 152,
    label = 'Scan QR code',
    className = '',
}) {
    const matrix = useMemo(() => {
        if (!value) return null;
        try {
            const qr = QRCode.create(String(value), { errorCorrectionLevel: 'M' });
            const count = qr.modules.size;
            const data = qr.modules.data;
            const rects = [];
            for (let row = 0; row < count; row++) {
                for (let col = 0; col < count; col++) {
                    if (data[row * count + col]) {
                        rects.push({ x: col, y: row });
                    }
                }
            }
            return { count, rects };
        } catch {
            return null;
        }
    }, [value]);

    if (!matrix) {
        return (
            <div
                className={`rounded-xl border flex items-center justify-center text-xs ${className}`}
                style={{
                    width: size,
                    height: size,
                    background: '#FFFFFF',
                    borderColor: 'var(--border)',
                    color: '#1F2937',
                }}
            >
                QR unavailable
            </div>
        );
    }

    const quietZone = 3;
    const viewSize = matrix.count + quietZone * 2;

    return (
        <div
            className={`inline-flex items-center justify-center rounded-xl p-2.5 border shadow-sm ${className}`}
            style={{
                background: '#FFFFFF',
                borderColor: 'var(--border-mid)',
                width: size + 20,
                height: size + 20,
            }}
        >
            <svg
                width={size}
                height={size}
                viewBox={`0 0 ${viewSize} ${viewSize}`}
                role="img"
                aria-label={label}
                shapeRendering="crispEdges"
                className="block"
            >
                <rect width={viewSize} height={viewSize} fill="#FFFFFF" />
                <g fill="#131314">
                    {matrix.rects.map((cell) => (
                        <rect
                            key={`${cell.x}-${cell.y}`}
                            x={cell.x + quietZone}
                            y={cell.y + quietZone}
                            width={1}
                            height={1}
                        />
                    ))}
                </g>
            </svg>
        </div>
    );
}
