import { NextResponse } from 'next/server';
import {
  signSessionToken,
  buildSessionCookieHeader,
  buildClearSessionCookieHeader,
} from '@/lib/sessionCookie';
import { getAuthUser } from '@/lib/mockBackend';

function getBackendBaseUrl() {
  const raw = process.env.BACKEND_INTERNAL_URL || process.env.NEXT_PUBLIC_API_URL || '';
  return raw.trim().replace(/\/+$/, '');
}

async function resolveVerifiedUser(request, accessToken) {
  const backendUrl = getBackendBaseUrl();

  if (!backendUrl) {
    const syntheticRequest = new Request(request.url, {
      headers: { authorization: `Bearer ${accessToken}` },
    });
    const mockUser = getAuthUser(syntheticRequest);
    if (!mockUser) {
      return { user: null, status: 401 };
    }
    return { user: mockUser, status: 200 };
  }

  let upstream;
  try {
    upstream = await fetch(`${backendUrl}/api/auth/me`, {
      method: 'GET',
      headers: {
        Authorization: `Bearer ${accessToken}`,
        Accept: 'application/json',
      },
      cache: 'no-store',
    });
  } catch {
    return { user: null, status: 503 };
  }

  if (!upstream.ok) {
    return { user: null, status: upstream.status === 401 || upstream.status === 403 ? 401 : 502 };
  }

  const user = await upstream.json();
  if (!user || !user.id || !user.role) {
    return { user: null, status: 401 };
  }
  return { user, status: 200 };
}

export async function POST(request) {
  let body;
  try {
    body = await request.json();
  } catch {
    return NextResponse.json({ detail: 'Invalid JSON request body' }, { status: 400 });
  }

  const accessToken = typeof body?.access_token === 'string' ? body.access_token.trim() : '';
  if (!accessToken) {
    return NextResponse.json({ detail: 'access_token is required' }, { status: 400 });
  }

  const { user, status } = await resolveVerifiedUser(request, accessToken);
  if (!user) {
    const response = NextResponse.json(
      { detail: status === 503 ? 'Authentication service unavailable' : 'Invalid or expired access token' },
      { status },
    );
    if (status === 401) {
      response.headers.set('Set-Cookie', buildClearSessionCookieHeader(request));
    }
    return response;
  }

  const sessionToken = signSessionToken({
    sub: String(user.id),
    role: user.role,
    email: user.email || '',
  });

  const response = NextResponse.json(
    {
      authenticated: true,
      role: user.role,
      user_id: String(user.id),
    },
    { status: 200 },
  );
  response.headers.set('Set-Cookie', buildSessionCookieHeader(sessionToken, request));
  return response;
}

export async function DELETE(request) {
  const response = NextResponse.json({ authenticated: false }, { status: 200 });
  response.headers.set('Set-Cookie', buildClearSessionCookieHeader(request));
  return response;
}
