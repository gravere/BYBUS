#include "LimbusEgoPassiveWidth.h"
#include <cassert>
#include <cstdio>

int main(){
    using namespace limbus_ego_passive_width;
    const auto actual=addition(735.2f,735.2f,1035.1f,130,33,40,1,340);
    assert(actual>142 && actual<144);
    assert(addition(735.2f,735.2f,1035.1f,130,33,40,1,60)==60);
    assert(addition(735.2f,735.2f,1035.1f,130,33,40,2,80)==40);
    assert(addition(209.2f,209.2f,209.2f,130,33,40,1,340)==0);
    assert(addition(735.2f,735.2f,1035.1f,130,33,40,1,-1)==0);
    assert(addition(735.2f,735.2f,NAN,130,33,40,1,340)==0);
    assert(addition(735.2f,735.2f,6000,130,33,40,1,1000)<=735.2f*.30f);
    Owned own{52,735.2f,100,878,171.4f};
    assert(own.matches(52,878,171.4f));
    assert(!own.matches(52,879,171.4f)&&!own.matches(53,878,171.4f)&&!own.matches(52,878,170.9f));
    std::puts("Bounded title width, b509 short/long widths and exact-owned geometry tests passed");
}
