#ifndef CLUSTER_START_FOCUS_H
#define CLUSTER_START_FOCUS_H

/* A startup-only retry budget. A live or deliberately stopped stream must
 * never acquire focus again through this path. Times are monotonic ms. */
struct cluster_start_focus {
    u64 next_retry_ms;
    u64 expires_ms;
    unsigned remaining;
    int setup_seen;
};

static inline void cluster_start_focus_cancel(struct cluster_start_focus *state)
{
    state->remaining = 0;
}

static inline void cluster_start_focus_open(struct cluster_start_focus *state)
{
    cluster_start_focus_cancel(state);
    state->setup_seen = 0;
}

static inline int cluster_start_focus_begin(struct cluster_start_focus *state, u64 now)
{
    if (state->setup_seen) return 0;
    state->setup_seen = 1;
    state->next_retry_ms = now + 3000;
    state->expires_ms = now + 10000;
    state->remaining = 2;
    return 1;
}

static inline int cluster_start_focus_retry(struct cluster_start_focus *state, u64 now)
{
    if (!state->remaining || now < state->next_retry_ms) return 0;
    if (now >= state->expires_ms) {
        cluster_start_focus_cancel(state);
        return 0;
    }
    --state->remaining;
    state->next_retry_ms = now + 3000;
    return 1;
}
#endif
