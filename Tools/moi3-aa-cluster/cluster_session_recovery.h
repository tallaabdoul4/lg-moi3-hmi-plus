#ifndef CLUSTER_SESSION_RECOVERY_H
#define CLUSTER_SESSION_RECOVERY_H

#define CLUSTER_RECOVERY_CODEC_LIMIT 1024U
enum cluster_recovery_phase { RECOVERY_IDLE, RECOVERY_RESUME, RECOVERY_PREFIX };

struct cluster_session_recovery {
    enum cluster_recovery_phase phase;
    int playing, focus_allowed;
    u32 attempted_generation;
    u64 resume_ms, expires_ms;
    unsigned codec_size, codec_flags;
    u8 codec[CLUSTER_RECOVERY_CODEC_LIMIT];
};

static inline void cluster_recovery_clear_codec(struct cluster_session_recovery *s)
{
    s->codec_size = s->codec_flags = 0;
}

static inline void cluster_recovery_cancel(struct cluster_session_recovery *s)
{
    s->phase = RECOVERY_IDLE;
    cluster_recovery_clear_codec(s);
}

static inline int cluster_recovery_begin(struct cluster_session_recovery *s, u32 generation, u64 now)
{
    if (!s->playing || !s->focus_allowed || !generation || s->attempted_generation == generation)
        return 0;
    s->attempted_generation = generation;
    s->phase = RECOVERY_RESUME;
    s->resume_ms = now + 250;
    s->expires_ms = now + 5000;
    cluster_recovery_clear_codec(s);
    return 1;
}

/* Annex-B H.264 access units. Return start and NAL-header offsets. */
static inline int cluster_recovery_nal(const u8 *data, unsigned size, unsigned from,
                                       unsigned *start, unsigned *nal)
{
    for (unsigned i = from; i + 3 < size; ++i) {
        if (data[i] || data[i + 1]) continue;
        unsigned prefix = data[i + 2] == 1 ? 3 :
            data[i + 2] == 0 && data[i + 3] == 1 ? 4 : 0;
        if (!prefix || i + prefix >= size) continue;
        *start = i;
        *nal = i + prefix;
        return 1;
    }
    return 0;
}

/* Retain only fresh SPS/PPS NALs. Return true for a usable IDR access unit.
 * Check every NAL boundary, including inline SPS/PPS preceding the IDR. */
static inline int cluster_recovery_scan(struct cluster_session_recovery *s,
                                        const u8 *data, unsigned size)
{
    unsigned start, nal;
    int idr = 0, predictive = 0;
    if (!data || !cluster_recovery_nal(data, size, 0, &start, &nal)) return 0;
    do {
        unsigned next_start, next_nal;
        int next = cluster_recovery_nal(data, size, nal + 1, &next_start, &next_nal);
        unsigned end = next ? next_start : size;
        unsigned type = data[nal] & 31U;
        if (!(data[nal] & 128U) && end > nal + 1) {
            if (type == 7 || type == 8) {
                unsigned length = end - start;
                if (length > CLUSTER_RECOVERY_CODEC_LIMIT - s->codec_size) {
                    cluster_recovery_clear_codec(s);
                    return 0;
                }
                for (unsigned i = start; i < end; ++i) s->codec[s->codec_size++] = data[i];
                s->codec_flags |= type == 7 ? 1U : 2U;
            } else if (type == 5) {
                idr = 1;
            } else if (type >= 1 && type <= 4) {
                predictive = 1;
            }
        }
        if (!next) break;
        start = next_start;
        nal = next_nal;
    } while (1);
    return idr && !predictive && s->codec_flags == 3;
}
#endif
