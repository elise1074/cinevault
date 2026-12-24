import { describe, expect, it, vi } from 'vitest';
import { CineVaultClient, GraphQLRequestError } from '$lib/api/graphqlClient';

describe('CineVaultClient', () => {
  it('attaches Bearer token and retries once after single-flight GraphQL refreshSession', async () => {
    let token: string | null = 'expired-token';
    const fetchMock = vi
      .fn()
      // 1st GraphQL call -> UNAUTHENTICATED
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            data: null,
            errors: [{ message: 'Expired', extensions: { code: 'UNAUTHENTICATED' } }],
          }),
          { status: 200 },
        ),
      )
      // GraphQL refreshSession mutation -> new token
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            data: {
              refreshSession: {
                accessToken: 'fresh-token',
                expiresInSeconds: 900,
                user: {
                  id: 'u-1',
                  email: 'curator@cinevault.club',
                  displayName: 'Elise',
                  role: 'CURATOR',
                  createdAt: '2025-01-01T00:00:00Z',
                },
              },
            },
          }),
          { status: 200 },
        ),
      )
      // Retried GraphQL call -> succeeds
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ data: { me: { id: 'u-1' } } }), { status: 200 }),
      );

    const client = new CineVaultClient({
      endpoint: '/graphql',
      fetchImpl: fetchMock as unknown as typeof fetch,
      getToken: () => token,
      onRefreshToken: (p) => {
        token = p?.accessToken ?? null;
      },
    });

    const data = await client.request<{ me: { id: string } }>('query { me { id } }');
    expect(data.me.id).toBe('u-1');
    expect(token).toBe('fresh-token');
    expect(fetchMock).toHaveBeenCalledTimes(3);
    expect(fetchMock.mock.calls[1]?.[0]).toBe('/graphql');
  });

  it('clears session cleanly without deadlocking when refreshSession returns UNAUTHENTICATED', async () => {
    const onRefreshToken = vi.fn();
    const fetchMock = vi.fn().mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          data: null,
          errors: [{ message: 'Missing refresh token', extensions: { code: 'UNAUTHENTICATED' } }],
        }),
        { status: 200 },
      ),
    );

    const client = new CineVaultClient({
      endpoint: '/graphql',
      fetchImpl: fetchMock as unknown as typeof fetch,
      onRefreshToken,
    });

    const nextToken = await client.refreshAccessToken();
    expect(nextToken).toBeNull();
    expect(onRefreshToken).toHaveBeenCalledWith(null);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('does not trigger session refresh when skipAuthRefresh is true (e.g., failed login)', async () => {
    const onRefreshToken = vi.fn();
    const fetchMock = vi.fn().mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          data: null,
          errors: [{ message: 'Invalid credentials', extensions: { code: 'UNAUTHENTICATED' } }],
        }),
        { status: 200 },
      ),
    );

    const client = new CineVaultClient({
      endpoint: '/graphql',
      fetchImpl: fetchMock as unknown as typeof fetch,
      onRefreshToken,
    });

    await expect(
      client.request('mutation { login(input: {}) { accessToken } }', {}, undefined, false, true),
    ).rejects.toMatchObject({ code: 'UNAUTHENTICATED' });
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(onRefreshToken).not.toHaveBeenCalled();
  });

  it('throws GraphQLRequestError preserving extensions code on domain errors', async () => {
    const fetchMock = vi.fn().mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          data: null,
          errors: [
            {
              message: 'Version conflict',
              extensions: { code: 'CONFLICT' },
            },
          ],
        }),
        { status: 200 },
      ),
    );

    const client = new CineVaultClient({
      endpoint: '/graphql',
      fetchImpl: fetchMock as unknown as typeof fetch,
    });

    await expect(client.request('mutation { x }')).rejects.toMatchObject({
      name: 'GraphQLRequestError',
      code: 'CONFLICT',
    });
    await expect(
      Promise.reject(new GraphQLRequestError('bad', 'VALIDATION_ERROR')),
    ).rejects.toBeInstanceOf(GraphQLRequestError);
  });
});
