export type ConnectionMode = 'sse' | 'polling' | 'connecting';

export function createLiveStream(onSyncEvent: () => void) {
  let mode = $state<ConnectionMode>('connecting');
  let lastEventAt = $state<number>(Date.now());
  let es: EventSource | null = null;
  let reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  let fallbackPollTimer: ReturnType<typeof setInterval> | null = null;
  let retryAttempt = 0;
  let stopped = false;

  function startFallbackPolling() {
    if (fallbackPollTimer) return;
    mode = 'polling';
    fallbackPollTimer = setInterval(() => {
      onSyncEvent();
    }, 10000);
  }

  function stopFallbackPolling() {
    if (fallbackPollTimer) {
      clearInterval(fallbackPollTimer);
      fallbackPollTimer = null;
    }
  }

  function connect() {
    if (stopped) return;
    if (es) {
      es.close();
      es = null;
    }

    mode = fallbackPollTimer ? 'polling' : 'connecting';
    const source = new EventSource('/api/alerts/stream');
    es = source;

    source.addEventListener('connected', () => {
      retryAttempt = 0;
      mode = 'sse';
      lastEventAt = Date.now();
      stopFallbackPolling();
    });

    source.addEventListener('sync-completed', () => {
      lastEventAt = Date.now();
      onSyncEvent();
    });

    source.addEventListener('heartbeat', () => {
      lastEventAt = Date.now();
    });

    source.onerror = () => {
      source.close();
      es = null;
      startFallbackPolling();

      if (!stopped) {
        const delayMs = Math.min(30000, 1500 * Math.pow(2, retryAttempt));
        retryAttempt += 1;
        reconnectTimer = setTimeout(connect, delayMs);
      }
    };
  }

  connect();

  return {
    get mode() {
      return mode;
    },
    get lastEventAt() {
      return lastEventAt;
    },
    destroy() {
      stopped = true;
      if (es) es.close();
      if (reconnectTimer) clearTimeout(reconnectTimer);
      stopFallbackPolling();
    }
  };
}
