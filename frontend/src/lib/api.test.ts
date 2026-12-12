import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, apiFetch } from '@/lib/api';
import {
  bootstrapSession,
  guardarSesion,
  haySesion,
  limpiarSesionLocal,
  observarPerdidaDeSesion,
} from '@/lib/auth';
import type { AuthResponse, Usuario } from '@/lib/tipos';

const USUARIO: Usuario = {
  id: 1,
  email: 'ana@example.com',
  nombre: 'Ana Pérez',
  rol: 'USER',
  activo: true,
  createdAt: '2026-01-01T10:00:00Z',
};

const SESION: AuthResponse = { accessToken: 'token-nuevo', expiresIn: 900, user: USUARIO };

const fetchMock = vi.fn<(ruta: string, init?: RequestInit) => Promise<Response>>();

function json(cuerpo: unknown, status = 200): Response {
  return new Response(JSON.stringify(cuerpo), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

function problem(status: number, title: string, detail: string): Response {
  return new Response(JSON.stringify({ title, status, detail }), {
    status,
    headers: { 'Content-Type': 'application/problem+json' },
  });
}

function cabeceras(peticion: number): Record<string, string> {
  return (fetchMock.mock.calls[peticion][1]?.headers ?? {}) as Record<string, string>;
}

beforeEach(() => {
  limpiarSesionLocal();
  fetchMock.mockReset();
  vi.stubGlobal('fetch', fetchMock);
});

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('apiFetch', () => {
  it('ante_un_401_refresca_la_sesion_y_reintenta_una_sola_vez', async () => {
    fetchMock
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(json(SESION))
      .mockResolvedValueOnce(json({ ok: true }));

    const datos = await apiFetch<{ ok: boolean }>('/api/v1/inmuebles/1');

    expect(datos).toEqual({ ok: true });
    expect(fetchMock).toHaveBeenCalledTimes(3);
    expect(String(fetchMock.mock.calls[1][0])).toContain('/api/v1/auth/refresh');
    expect(cabeceras(1)['X-Requested-With']).toBe('XMLHttpRequest');
    expect(cabeceras(1)).not.toHaveProperty('Authorization');
    expect(cabeceras(2).Authorization).toBe('Bearer token-nuevo');
    expect(fetchMock.mock.calls[2][1]?.credentials).toBe('include');
  });

  it('si_el_refresh_es_rechazado_por_el_servidor_anuncia_la_sesion_caducada', async () => {
    fetchMock
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(problem(401, 'no-autenticado', 'Sesión inválida o caducada'));

    const observador = vi.fn();
    const baja = observarPerdidaDeSesion(observador);
    guardarSesion({ accessToken: 'token-viejo', expiresIn: 900, user: USUARIO });

    await expect(apiFetch('/api/v1/inmuebles')).rejects.toMatchObject({
      name: 'ApiError',
      status: 401,
      title: 'Sesión caducada',
    });
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(observador).toHaveBeenCalledTimes(1);
    expect(haySesion()).toBe(false);
    baja();
  });

  it('si_el_refresh_falla_por_red_conserva_la_sesion_en_memoria', async () => {
    fetchMock
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockRejectedValueOnce(new TypeError('Failed to fetch'));

    const observador = vi.fn();
    const baja = observarPerdidaDeSesion(observador);
    guardarSesion({ accessToken: 'token-viejo', expiresIn: 900, user: USUARIO });

    await expect(apiFetch('/api/v1/inmuebles')).rejects.toMatchObject({
      status: 0,
      title: 'Error de conexión',
    });
    expect(observador).not.toHaveBeenCalled();
    expect(haySesion()).toBe(true);
    baja();
  });

  it('un_segundo_401_tras_refrescar_no_vuelve_a_refrescar_y_anuncia', async () => {
    fetchMock
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(json(SESION))
      .mockResolvedValueOnce(new Response(null, { status: 401 }));

    const observador = vi.fn();
    const baja = observarPerdidaDeSesion(observador);
    guardarSesion({ accessToken: 'token-viejo', expiresIn: 900, user: USUARIO });

    await expect(apiFetch('/api/v1/inmuebles')).rejects.toBeInstanceOf(ApiError);
    expect(fetchMock).toHaveBeenCalledTimes(3);
    expect(observador).toHaveBeenCalledTimes(1);
    expect(haySesion()).toBe(false);
    baja();
  });

  it('rechaza_rutas_absolutas_sin_tocar_la_red', async () => {
    await expect(apiFetch('https://evil.example/api')).rejects.toThrow(
      'ruta externa no permitida',
    );
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it('con_formdata_envia_el_formulario_sin_content_type_json', async () => {
    fetchMock.mockResolvedValueOnce(json({ ok: true }));
    const formData = new FormData();
    formData.append('file', new File(['bytes'], 'a.webp'));

    const datos = await apiFetch<{ ok: boolean }>('/api/v1/admin/inmuebles/7/media/upload', {
      method: 'POST',
      formData,
    });

    expect(datos).toEqual({ ok: true });
    const init = fetchMock.mock.calls[0][1];
    expect(init?.body).toBe(formData);
    // El boundary lo pone el navegador: fijar Content-Type lo rompería.
    expect(cabeceras(0)).not.toHaveProperty('Content-Type');
    expect(init?.credentials).toBe('include');
  });
});

describe('refresh', () => {
  it('serializa_el_refresh_entre_pestanas_con_web_locks', async () => {
    const peticiones: string[] = [];
    vi.stubGlobal('navigator', {
      locks: {
        request: (nombre: string, callback: () => Promise<unknown>) => {
          peticiones.push(nombre);
          return callback();
        },
      },
    });
    fetchMock.mockResolvedValueOnce(json(SESION));

    await expect(bootstrapSession()).resolves.toEqual(SESION);

    expect(peticiones).toEqual(['manti-refresh']);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('funciona_sin_web_locks_en_navegadores_que_no_lo_soportan', async () => {
    fetchMock.mockResolvedValueOnce(json(SESION));

    await expect(bootstrapSession()).resolves.toEqual(SESION);
    expect(haySesion()).toBe(true);
    expect(cabeceras(0)['X-Requested-With']).toBe('XMLHttpRequest');
  });

  it('si_el_lock_de_web_locks_rechaza_degrada_al_camino_sin_lock', async () => {
    vi.stubGlobal('navigator', {
      locks: {
        request: () => Promise.reject(new DOMException('The operation was aborted', 'AbortError')),
      },
    });
    fetchMock.mockResolvedValueOnce(json(SESION));

    // No debe escapar una excepción cruda: se degrada y el refresh acaba bien.
    await expect(bootstrapSession()).resolves.toEqual(SESION);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(haySesion()).toBe(true);
  });

  it('un_refresh_con_payload_invalido_no_produce_un_ApiError_200', async () => {
    fetchMock
      .mockResolvedValueOnce(new Response(null, { status: 401 }))
      .mockResolvedValueOnce(new Response('esto-no-es-json', { status: 200 }));

    await expect(apiFetch('/api/v1/inmuebles')).rejects.toMatchObject({
      status: 0,
      title: 'Error de conexión',
    });
  });

  it('bootstrap_devuelve_null_cuando_no_hay_sesion', async () => {
    fetchMock.mockResolvedValueOnce(problem(401, 'no-autenticado', 'Sesión inválida o caducada'));

    await expect(bootstrapSession()).resolves.toBeNull();
    expect(haySesion()).toBe(false);
  });
});
