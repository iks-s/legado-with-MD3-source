package io.legado.app.domain.gateway

import io.legado.app.domain.model.AiVideoRequest
import io.legado.app.domain.model.AiVideoResult

interface AiVideoGateway {
    /**
     * Submits once, polls within a finite budget and downloads the completed video.
     * Coroutine cancellation stops local HTTP/polling/download; Agnes documents no remote cancel API.
     */
    suspend fun generate(request: AiVideoRequest): AiVideoResult
}
