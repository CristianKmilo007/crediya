package co.crediya.solicitudes.application.port.out;

import co.crediya.solicitudes.domain.TasaInteres;

/** Puerto de salida: la tasa de interés vigente hoy. La infraestructura decide de dónde sale (caché o base de datos). */
public interface TasaVigentePort {

    TasaInteres obtener();
}
