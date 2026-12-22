import { DOCUMENT } from '@angular/common';
import { inject, Injectable } from '@angular/core';

import { ConfigTarjetas } from '@/features/creditos/models/credito.model';

/**
 * Direcciones de Openpay.js y de la API de Openpay. Están aquí, juntas, para ajustarlas en un solo lugar. La
 * política de seguridad de nginx (`frontend/nginx/default.conf.template`) permite exactamente estos orígenes: si
 * cambia una, cambie la otra.
 *
 *  - los dos scripts se cargan en este orden: primero el núcleo y después el de huella del dispositivo;
 *  - son los de Openpay Colombia (`resources.openpay.co`), como indica su documentación (páginas "Openpay.js" y
 *    "Anti-Fraudes"). Los de `openpay.s3.amazonaws.com` son la versión de México: envían la tarjeta y la huella
 *    del dispositivo a `api.openpay.mx` y `sandbox-api.openpay.mx`, no a la API de Colombia (se comprobó en vivo);
 *  - la API es adonde Openpay.js envía la tarjeta para convertirla en token (sandbox y producción).
 */
export const URL_SCRIPT_OPENPAY = 'https://resources.openpay.co/openpay.v1.min.js';
export const URL_SCRIPT_OPENPAY_DATOS = 'https://resources.openpay.co/openpay-data.v1.min.js';
export const URL_API_OPENPAY_SANDBOX = 'https://sandbox-api.openpay.co';
export const URL_API_OPENPAY = 'https://api.openpay.co';

/** Milisegundos que se espera a que cada script cargue antes de darlo por fallido. */
export const TIEMPO_MAXIMO_SCRIPT_MS = 15_000;

/** Nombre del campo oculto que Openpay.js agrega al formulario con el identificador del dispositivo. */
export const CAMPO_SESION_DISPOSITIVO = 'deviceSessionId';

/** Mensajes en español para el cliente. */
export const MENSAJE_OPENPAY_NO_CARGO =
  'No se pudo preparar el formulario de la tarjeta. Revise su conexión e intente de nuevo.';
export const MENSAJE_TARJETA_ILEGIBLE =
  'No se pudo leer la tarjeta. Revise los datos e intente otra vez.';

/** Respuesta de error de Openpay.js. Su `description` viene en inglés: por eso se traduce por `error_code`. */
interface RespuestaErrorOpenpay {
  status?: number;
  message?: string;
  data?: { description?: string; error_code?: number };
}

/** Respuesta correcta de Openpay.js al crear un token. */
interface RespuestaTokenOpenpay {
  data: { id: string };
}

/** Lo mínimo que se usa del objeto global `OpenPay` que define Openpay.js. */
export interface OpenPayGlobal {
  setId(merchantId: string): void;
  setApiKey(llavePublica: string): void;
  setSandboxMode(sandbox: boolean): void;
  token: {
    extractFormAndCreate(
      idFormulario: string,
      alExito: (respuesta: RespuestaTokenOpenpay) => void,
      alError: (respuesta: RespuestaErrorOpenpay) => void,
    ): void;
  };
  deviceData: {
    setup(idFormulario: string, nombreCampo: string): string;
  };
}

/** La ventana tal como Openpay.js la deja: con `OpenPay` solo después de cargar sus scripts. */
type VentanaConOpenpay = Window & { OpenPay?: OpenPayGlobal };

/** El script no cargó (red, bloqueo o tiempo agotado) o no dejó el objeto `OpenPay`. */
export class ErrorCargaOpenpay extends Error {
  constructor() {
    super(MENSAJE_OPENPAY_NO_CARGO);
    this.name = 'ErrorCargaOpenpay';
  }
}

/** Openpay rechazó la lectura de la tarjeta. `mensaje` ya está en español y no contiene datos de la tarjeta. */
export class ErrorTarjetaOpenpay extends Error {
  constructor(
    readonly mensaje: string,
    /** Código numérico de Openpay (`error_code`), o `null` si no vino. */
    readonly codigo: number | null,
  ) {
    super(mensaje);
    this.name = 'ErrorTarjetaOpenpay';
  }
}

/**
 * Traduce el `error_code` de Openpay.js a un mensaje en español:
 * 2004 o 2007 número no válido; 2005 tarjeta vencida; 2006 o 2009 código de seguridad no válido;
 * 1001 datos incompletos; cualquier otro, un mensaje general.
 */
export function mensajeDeErrorOpenpay(codigo: number | null | undefined): string {
  switch (codigo) {
    case 2004:
    case 2007:
      return 'El número de la tarjeta no es válido.';
    case 2005:
      return 'La tarjeta está vencida.';
    case 2006:
    case 2009:
      return 'El código de seguridad no es válido.';
    case 1001:
      return 'Revise los datos de la tarjeta.';
    default:
      return MENSAJE_TARJETA_ILEGIBLE;
  }
}

/**
 * Carga y maneja Openpay.js, la librería de Openpay que lee la tarjeta directamente del formulario de la página y
 * la convierte en un token. Así CrediYa solo recibe el token y el identificador del dispositivo: el número, el
 * vencimiento y el CVV nunca pasan por el backend, por el estado de Angular, por los registros ni por el
 * almacenamiento del navegador.
 *
 *  - Los scripts se inyectan solo cuando una pantalla llama a `preparar` (nunca al iniciar la aplicación), una
 *    vez y en orden. Si fallan o tardan demasiado, `preparar` rechaza con `ErrorCargaOpenpay` y el siguiente
 *    intento vuelve a cargarlos.
 *  - Este servicio nunca registra en consola ni conserva datos de la tarjeta ni respuestas de Openpay.
 *
 * Equivalente en React: un hook `useScript` con la configuración de la librería, sin estado propio.
 */
@Injectable({ providedIn: 'root' })
export class OpenpayService {
  private readonly documento = inject(DOCUMENT);

  /** La carga en curso o terminada con éxito; se descarta si falla, para poder reintentar. */
  private carga: Promise<OpenPayGlobal> | null = null;
  /** Identificadores de dispositivo ya creados, por formulario: `setup` agrega un iframe cada vez que se llama. */
  private readonly sesiones = new Map<string, string>();

  /** Carga los scripts (una sola vez) y configura Openpay con los datos públicos de la cuenta. */
  async preparar(config: ConfigTarjetas): Promise<void> {
    this.carga ??= this.cargarScripts().catch((fallo: unknown) => {
      this.carga = null;
      throw fallo;
    });
    const openpay = await this.carga;
    openpay.setId(config.merchantId);
    openpay.setApiKey(config.llavePublica);
    openpay.setSandboxMode(config.sandbox);
  }

  /**
   * Identificador del dispositivo para la antifraude de Openpay. Agrega al formulario un campo oculto con ese
   * identificador (sin datos de la tarjeta). Requiere haber llamado a `preparar`.
   */
  sesionDispositivo(idFormulario: string): string {
    const guardada = this.sesiones.get(idFormulario);
    if (guardada !== undefined) {
      return guardada;
    }
    const sesion = this.openpay().deviceData.setup(idFormulario, CAMPO_SESION_DISPOSITIVO);
    this.sesiones.set(idFormulario, sesion);
    return sesion;
  }

  /**
   * Lee los campos con `data-openpay-card` del formulario `idFormulario` y crea el token. Resuelve con el id del
   * token; rechaza con `ErrorTarjetaOpenpay` (mensaje en español) si Openpay no aceptó la tarjeta.
   */
  crearToken(idFormulario: string): Promise<string> {
    return new Promise<string>((resolver, rechazar) => {
      this.openpay().token.extractFormAndCreate(
        idFormulario,
        (respuesta) => resolver(respuesta.data.id),
        (respuesta) => {
          const codigo = respuesta?.data?.error_code;
          const numero = typeof codigo === 'number' ? codigo : null;
          rechazar(new ErrorTarjetaOpenpay(mensajeDeErrorOpenpay(numero), numero));
        },
      );
    });
  }

  /** El objeto global `OpenPay`; falla si aún no se cargaron los scripts. */
  private openpay(): OpenPayGlobal {
    const global = (this.documento.defaultView as VentanaConOpenpay | null)?.OpenPay;
    if (global === undefined) {
      throw new ErrorCargaOpenpay();
    }
    return global;
  }

  /** Carga los dos scripts en orden y comprueba que quedó el objeto global. */
  private async cargarScripts(): Promise<OpenPayGlobal> {
    await this.cargarScript(URL_SCRIPT_OPENPAY);
    await this.cargarScript(URL_SCRIPT_OPENPAY_DATOS);
    return this.openpay();
  }

  /** Agrega un `<script>` al `<head>` y espera a que cargue; rechaza si falla o pasa el tiempo máximo. */
  private cargarScript(url: string): Promise<void> {
    return new Promise<void>((resolver, rechazar) => {
      const script = this.documento.createElement('script');
      const limpiar = (): void => {
        clearTimeout(temporizador);
        script.onload = null;
        script.onerror = null;
      };
      const fallar = (): void => {
        limpiar();
        script.remove();
        rechazar(new ErrorCargaOpenpay());
      };
      const temporizador = setTimeout(fallar, TIEMPO_MAXIMO_SCRIPT_MS);
      script.src = url;
      script.async = false;
      script.onload = () => {
        limpiar();
        resolver();
      };
      script.onerror = fallar;
      this.documento.head.appendChild(script);
    });
  }
}
