package com.example.gradox2.service.interfaces;

import com.example.gradox2.presentation.dto.stats.UptimeStatusResponse;

public interface IUptimeStatusService {

    /**
     * Estado normalizado del monitor externo de cron-job.org. Nunca lanza: si el proveedor no
     * responde o cambia su contrato, devuelve UNKNOWN para que el frontend oculte el widget.
     */
    UptimeStatusResponse getStatus();
}
