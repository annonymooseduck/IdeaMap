package com.hinz.ideamap.queue

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withTimeoutOrNull

/** A lost/changed network cancels the previous settling timer. */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
suspend fun awaitStableNetwork(networks:Flow<String?>,settleMs:Long=10_000,timeoutMs:Long=25_000):Boolean =
    withTimeoutOrNull(timeoutMs) {
        networks.distinctUntilChanged().transformLatest { network ->
            if(network!=null){delay(settleMs);emit(true)}
        }.firstOrNull() ?: false
    } ?: false
