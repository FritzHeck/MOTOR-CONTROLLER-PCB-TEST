/* Nucleo A* para el autorruteador de pistas (2 capas, 8 direcciones, penalizacion de giros).
   Estados: (capa, y, x, direccion de la ultima jugada 0..7, 8 = ninguna).
   Compilar:  gcc -O2 -shared -fPIC -o libastar.so astar.c -lm */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>

typedef struct { float f; int s; } HE;
static HE *heap = NULL;
static int hn = 0, hcap = 0;

static void hpush(float f, int s) {
    if (hn >= hcap) { hcap = hcap ? hcap * 2 : 1 << 16; heap = (HE *)realloc(heap, hcap * sizeof(HE)); }
    int i = hn++;
    while (i > 0) {
        int p = (i - 1) / 2;
        if (heap[p].f <= f) break;
        heap[i] = heap[p];
        i = p;
    }
    heap[i].f = f; heap[i].s = s;
}

static HE hpop(void) {
    HE top = heap[0];
    HE last = heap[--hn];
    if (hn > 0) {
        int i = 0;
        for (;;) {
            int c = 2 * i + 1;
            if (c >= hn) break;
            if (c + 1 < hn && heap[c + 1].f < heap[c].f) c++;
            if (heap[c].f >= last.f) break;
            heap[i] = heap[c];
            i = c;
        }
        heap[i] = last;
    }
    return top;
}

static const int DX[8] = {1, 1, 0, -1, -1, -1, 0, 1};
static const int DY[8] = {0, 1, 1, 1, 0, -1, -1, -1};

static float *gcost = NULL;
static int *parent = NULL;
static long cap_states = 0;

/* par: 0..2 costo L0 (horizontal, vertical, diagonal); 3..5 costo L1; 6 giro 45; 7 giro 90; 8 via;
        9 descuento por cobre propio; 10 peso heuristica; 11 paso minimo heuristica */
int route(int W, int H, int x0, int y0, int x1, int y1,
          const uint8_t *allow, const uint8_t *viaok, const uint8_t *own,
          const int *starts, int ns, const uint8_t *goal, int gx, int gy,
          const float *par, int *out, int maxout)
{
    long HW = (long)H * W;
    long nst = 2 * HW * 9;
    if (nst > cap_states) {
        free(gcost); free(parent);
        gcost = (float *)malloc(nst * sizeof(float));
        parent = (int *)malloc(nst * sizeof(int));
        cap_states = nst;
    }
    for (long i = 0; i < nst; i++) { gcost[i] = 1e30f; parent[i] = -1; }
    hn = 0;
    float hw = par[10], ms = par[11];
    #define HEUR(nx, ny) (hw * ms * (float)(fmaxf(abs((nx) - gx), abs((ny) - gy)) + 0.41421356f * fminf(abs((nx) - gx), abs((ny) - gy))))
    for (int i = 0; i < ns; i++) {
        long cell = starts[i];
        int l = (int)(cell / HW);
        int rem = (int)(cell % HW);
        int y = rem / W, x = rem % W;
        long s = cell * 9 + 8;
        if (gcost[s] > 0.0f) { gcost[s] = 0.0f; hpush(HEUR(x, y), (int)s); }
    }
    int found = -1;
    while (hn > 0) {
        HE e = hpop();
        int s = e.s;
        long cell = s / 9;
        int dir = (int)(s % 9);
        int l = (int)(cell / HW);
        int rem = (int)(cell % HW);
        int y = rem / W, x = rem % W;
        float g = gcost[s];
        if (e.f > g + HEUR(x, y) + 1e-3f) continue;
        if (goal[cell]) { found = s; break; }
        for (int d = 0; d < 8; d++) {
            int pen = 0;
            if (dir != 8) {
                int dl = (d - dir) & 7;
                if (dl > 4) dl = 8 - dl;
                if (dl >= 3) continue;
                pen = dl == 1 ? 1 : (dl == 2 ? 2 : 0);
            }
            int nx = x + DX[d], ny = y + DY[d];
            if (nx < x0 || nx > x1 || ny < y0 || ny > y1) continue;
            long ncell = ((long)l * H + ny) * W + nx;
            if (!allow[ncell]) continue;
            int diag = d & 1;
            if (diag) {
                if (!allow[((long)l * H + y) * W + nx]) continue;
                if (!allow[((long)l * H + ny) * W + x]) continue;
            }
            float step;
            if (diag) step = par[l * 3 + 2];
            else if (d == 0 || d == 4) step = par[l * 3 + 0];
            else step = par[l * 3 + 1];
            if (own[ncell]) step *= par[9];
            float ng = g + step + (pen == 1 ? par[6] : (pen == 2 ? par[7] : 0.0f));
            long ns2 = ncell * 9 + d;
            if (ng < gcost[ns2]) {
                gcost[ns2] = ng; parent[ns2] = s;
                hpush(ng + HEUR(nx, ny), (int)ns2);
            }
        }
        if (viaok[(long)y * W + x]) {
            int ol = 1 - l;
            long ocell = ((long)ol * H + y) * W + x;
            if (allow[ocell]) {
                float ng = g + par[8];
                long ns2 = ocell * 9 + 8;
                if (ng < gcost[ns2]) {
                    gcost[ns2] = ng; parent[ns2] = s;
                    hpush(ng + HEUR(x, y), (int)ns2);
                }
            }
        }
    }
    if (found < 0) return -1;
    int n = 0;
    for (int s = found; s >= 0; s = parent[s]) n++;
    if (n > maxout) return -2;
    int k = n;
    for (int s = found; s >= 0; s = parent[s]) { out[--k] = (int)(s / 9); }
    return n;
}
