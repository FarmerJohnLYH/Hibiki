// Host-only policy test. Inject known integer blocks instead of relying on a
// driver's timing or a particular GPU. verify.sh also tests the real shader.
#include "../accel/bridge.cpp"
#include <cassert>
static std::vector<int32_t> fixture(rows*8*maxCols);
static bool fail=false;
HibikiQ6::~HibikiQ6() = default;
bool HibikiQ6::init(const void *,uint32_t) noexcept {return false;}
const int32_t *HibikiQ6::project(const void *,uint32_t) noexcept {
    return fail?nullptr:fixture.data();
}

int main(){
    int weight;
    constexpr size_t stride=8*292;
    unsigned char activation[maxCols][stride]{};
    std::vector<float> out(rows*maxCols+1),expected(rows*maxCols);
    for (int c=0;c<maxCols;c++){
        for (int j=0;j<8;j++){
            float scale=static_cast<float>(1+c*8+j);
            std::memcpy(activation[c]+j*292,&scale,4);
            for (int r=0;r<rows;r++){
                int index=c*rows+r;
                int value=(r%131)+c-j;
                fixture[index*8+j]=value;
                expected[index]+=scale*value;
            }
        }
    }
    auto create=[&]{
        auto *p=static_cast<Projection*>(hibiki_create());
        assert(p && !hibiki_create());
        p->weights=&weight;
        p->gpu.reset(new HibikiQ6);
        p->scales.assign(rows*8,1.f);
        return p;
    };
    auto *p=create();
    auto project=[&](int cols){
        std::fill(out.begin(),out.end(),-42.f);
        int result=hibiki_project(p,&weight,activation,out.data(),cols);
        if(result){
            assert(std::equal(expected.begin(),expected.begin()+rows*cols,out.begin()));
            assert(out[rows*cols]==-42.f);
        }
        return result;
    };
    assert(!project(0)&&!project(5));
    for(int step=0;step<4;++step){
        for(int cols:{4,2,1,3}){
            assert(!project(cols));
            assert(p->checking==cols && out[0]==-42.f);
            // Simulate a 2-column slowdown, not a correctness failure.
            p->start=Clock::now()-std::chrono::seconds(1);
            if(step)p->trials[cols-1].vk[step-1]=cols==2?2.:0.5;
            hibiki_observe(p,expected.data(),cols);
        }
    }
    assert(rejected==2 && !unsupported && p->probe.empty());
    assert(project(1)&&!project(2)&&project(3)&&project(4));
    p->trials[3].budget=0;
    for(int i=0;i<7;i++)assert(project(4));
    assert(!project(4)&&project(1));
    fail=true;
    assert(!project(1)&&!p->gpu);
    hibiki_release(p);
    fail=false;
    rejected=0;
    p=create();
    assert(!project(4));
    expected.back()+=1;
    hibiki_observe(p,expected.data(),4);
    assert(unsupported && !p->gpu && !project(1));
    hibiki_release(p);
    assert(!hibiki_create());
    std::puts("PASS: independent widths, timing gate, slow-device fallback, device error, last-column mismatch");
}
