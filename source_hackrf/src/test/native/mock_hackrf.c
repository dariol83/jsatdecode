/* Hardware-free libhackrf ABI test double. Linux/POSIX only; never ship as a driver. */
#define _POSIX_C_SOURCE 200809L
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <pthread.h>
#include <stdatomic.h>
#include <time.h>

typedef struct {
    pthread_t thread;
    atomic_int running;
    int started, mode, configured_rate, configured_freq, configured_lna, configured_vga;
    uint8_t amp, bias;
    int (*callback)(void *);
} device;
typedef struct {
    device *dev;
    uint8_t *buffer;
    int buffer_length, valid_length;
    void *rx_ctx, *tx_ctx;
} transfer;
static atomic_int initialized, opened;

int hackrf_init(void) { atomic_store(&initialized, 1); return 0; }
int hackrf_exit(void) { if (atomic_load(&opened)) return -1; atomic_store(&initialized, 0); return 0; }
int hackrf_open_by_serial(const char *serial, device **out) {
    if (!atomic_load(&initialized) || (serial && strcmp(serial,"fail_open")==0)) return -5;
    device *d=calloc(1,sizeof(*d));
    if (!d) return -1;
    atomic_init(&d->running,0);
    if (serial && strcmp(serial,"malformed")==0) d->mode=1;
    if (serial && strcmp(serial,"stall")==0) d->mode=2;
    if (serial && strcmp(serial,"bad_config")==0) d->mode=3;
    if (serial && strcmp(serial,"flood")==0) d->mode=4;
    if (serial && strcmp(serial,"disconnect")==0) d->mode=5;
    if (serial && strcmp(serial,"bad_start")==0) d->mode=6;
    *out=d; atomic_fetch_add(&opened,1); return 0;
}
int hackrf_set_freq(device *d, uint64_t f) {
    if (f==123456789ULL || !d->configured_rate) return -2;
    d->configured_freq=1; return 0;
}
int hackrf_set_sample_rate(device *d,double r) {
    if (d->mode==3 || r!=8000000.0) return -2;
    d->configured_rate=1; return 0;
}
int hackrf_set_baseband_filter_bandwidth(device *d,uint32_t b) {
    return d->configured_rate && b==1750000 ? 0 : -2;
}
int hackrf_set_lna_gain(device *d,uint32_t g) { d->configured_lna=1; return g<=40 && g%8==0 ? 0:-2; }
int hackrf_set_vga_gain(device *d,uint32_t g) { d->configured_vga=1; return g<=62 && g%2==0 ? 0:-2; }
int hackrf_set_amp_enable(device *d,uint8_t v) { d->amp=v; return v<=1?0:-2; }
int hackrf_set_antenna_enable(device *d,uint8_t v) { d->bias=v; return v<=1?0:-2; }
static void *produce(void *arg) {
    device *d=arg;
    uint8_t buf[2048];
    const uint8_t pattern[]={128,127,0,255,1,254,64,192};
    int sequence=0;
    while (atomic_load(&d->running)) {
        if (d->mode==5) break;
        if (d->mode!=2) {
            int length=d->mode==1?3:(sequence%2==0?520:1016);
            if (d->mode==4) length=2048;
            for (int i=0;i<length;i++) buf[i]=pattern[(sequence+i)%8];
            transfer t={d,buf,sizeof(buf),length,NULL,NULL};
            if (d->callback(&t)!=0) break;
            sequence+=length;
            memset(buf,0x55,sizeof(buf)); // invalidate memory immediately after the callback
        }
        if (d->mode!=4) { struct timespec delay={0,10000000}; nanosleep(&delay,NULL); }
    }
    atomic_store(&d->running,0);
    return NULL;
}
int hackrf_start_rx(device *d,int (*cb)(void *),void *ctx) {
    (void)ctx;
    if (d->mode==6 || !d->configured_freq || !d->configured_lna || !d->configured_vga) return -2;
    d->callback=cb; atomic_store(&d->running,1);
    if (pthread_create(&d->thread,NULL,produce,d)) return -1;
    d->started=1; return 0;
}
int hackrf_is_streaming(device *d) { return atomic_load(&d->running)?1:-1003; }
int hackrf_stop_rx(device *d) {
    atomic_store(&d->running,0);
    if (d->started) { pthread_join(d->thread,NULL); d->started=0; }
    return 0;
}
int hackrf_close(device *d) {
    hackrf_stop_rx(d);
    int bias=d->bias;
    free(d); atomic_fetch_sub(&opened,1);
    return bias ? -2 : 0;
}
