#include "../exact-argmax.h"
#include <cassert>
#include <cstdint>
#include <cstring>
#include <limits>
#include <random>
#include <vector>

int main() {
    std::mt19937 rng(132);
    for (int n : {1, 2, 15, 16, 17, 31, 32, 33, 128, 1023, 131072, 524288}) {
        std::vector<float> x(n);
        for (int j=0; j<64; ++j) {
            for (auto &v : x) {
                uint32_t bits = rng();
                if (j%2) v = static_cast<float>(bits%8);
                else std::memcpy(&v,&bits,sizeof v);
            }
            if (j%7==0) x[0]=std::numeric_limits<float>::quiet_NaN();
            if (j%11==0) x[n/2]=std::numeric_limits<float>::infinity();
            if (j%17==0) {std::fill(x.begin(),x.end(),-0.f); x[n/2]=0.f;}
            if (first_max(x.data(), n)!=std::max_element(x.begin(),x.end())-x.begin()) return 1;
        }
    }
}
