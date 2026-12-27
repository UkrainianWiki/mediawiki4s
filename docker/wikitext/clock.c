/* The time that PHP sees stands still at $STOPPED_AT, in seconds since 1970. */
#define _GNU_SOURCE
#include <stdlib.h>
#include <sys/time.h>
#include <time.h>

static time_t stopped(void) { const char *at = getenv("STOPPED_AT"); return at ? atoll(at) : 0; }

time_t time(time_t *t) { if (t) *t = stopped(); return stopped(); }

int gettimeofday(struct timeval *restrict tv, void *restrict tz) {
	(void) tz;
	tv->tv_sec = stopped(); tv->tv_usec = 0; return 0;
}
