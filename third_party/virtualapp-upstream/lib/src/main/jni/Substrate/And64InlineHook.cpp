/*
 *  @date   : 2018/04/18
 *  @author : Rprop (r_prop@outlook.com)
 *  https://github.com/Rprop/And64InlineHook
 */
/*
 MIT License

 Copyright (c) 2018 Rprop (r_prop@outlook.com)

 Permission is hereby granted, free of charge, to any person obtaining a copy
 of this software and associated documentation files (the "Software"), to deal
 in the Software without restriction, including without limitation the rights
 to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 copies of the Software, and to permit persons to whom the Software is
 furnished to do so, subject to the following conditions:

 The above copyright notice and this permission notice shall be included in all
 copies or substantial portions of the Software.

 THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 SOFTWARE.
 */
#define  __STDC_FORMAT_MACROS

#if defined(__aarch64__) || defined(A64_RELOCATOR_TEST)

#include <cassert>
#include <string.h>
#include <stdlib.h>
#if !defined(A64_RELOCATOR_TEST)
#include <sys/mman.h>
#include <pthread.h>
#include <errno.h>
#include "../Foundation/RuntimePage.h"
#endif
#include "And64InlineHook.hpp"
#define   A64_MAX_INSTRUCTIONS 5
#define   A64_MAX_REFERENCES   (A64_MAX_INSTRUCTIONS * 2)
#define   A64_NOP              0xd503201fu
#define   A64_JNIEXPORT        __attribute__((visibility("default")))
#if defined(A64_RELOCATOR_TEST)
#define __flush_cache(c, n) ((void) 0)
#else
#define __flush_cache(c, n)        __builtin___clear_cache(reinterpret_cast<char *>(c), reinterpret_cast<char *>(c) + n)
#endif

// Adapted from limbusZhCN PR #17. Decode signed ISA immediates before arithmetic.
static inline int64_t __signed_immediate(uint32_t value, unsigned bits) {
    const int64_t sign = int64_t(1) << (bits - 1u);
    return (static_cast<int64_t>(value) ^ sign) - sign;
}
static inline int64_t __address_immediate(uint32_t instruction) {
    return __signed_immediate(((instruction >> 5u) & 0x7ffffu) << 2u
                                      | ((instruction >> 29u) & 3u), 21u);
}
static inline size_t __trampoline_capacity_bytes(size_t count) {
    return (count * 10u + 6u) * sizeof(uint32_t);
}


typedef uint32_t *__restrict *__restrict instruction;
typedef struct context
{
    struct fix_info
    {
        uint32_t *bp;
        uint32_t  ls; // left-shift counts
        uint32_t  ad; // & operand
    };
    struct insns_info
    {
        union
        {
            uint64_t insu;
            int64_t  ins;
            void    *insp;
        };
        fix_info fmap[A64_MAX_REFERENCES];
    };
    int64_t    basep;
    int64_t    endp;
    insns_info dat[A64_MAX_INSTRUCTIONS];

public:
    inline bool is_in_fixing_range(const int64_t absolute_addr) {
        return absolute_addr >= this->basep && absolute_addr < this->endp;
    }
    inline intptr_t get_ref_ins_index(const int64_t absolute_addr) {
        return static_cast<intptr_t>((absolute_addr - this->basep) / sizeof(uint32_t));
    }
    inline intptr_t get_and_set_current_index(uint32_t *__restrict inp, uint32_t *__restrict outp) {
        intptr_t current_idx = this->get_ref_ins_index(reinterpret_cast<int64_t>(inp));
        this->dat[current_idx].insp = outp;
        return current_idx;
    }
    inline void reset_current_ins(const intptr_t idx, uint32_t *__restrict outp) {
        this->dat[idx].insp = outp;
    }
    void insert_fix_map(const intptr_t idx, uint32_t *bp, uint32_t ls = 0u, uint32_t ad = 0xffffffffu) {
        for (auto &f : this->dat[idx].fmap) {
            if (f.bp == NULL) {
                f.bp = bp;
                f.ls = ls;
                f.ad = ad;
                return;
            } //if
        }
        // What? GGing..
    }
    void process_fix_map(const intptr_t idx) {
        for (auto &f : this->dat[idx].fmap) {
            if (f.bp == NULL) break;
            *(f.bp) = *(f.bp) | (((int32_t(this->dat[idx].ins - reinterpret_cast<int64_t>(f.bp)) >> 2) << f.ls) & f.ad);
            f.bp = NULL;
        }
    }
} context;

//-------------------------------------------------------------------------

static bool __fix_branch_imm(instruction inpp, instruction outpp, context *ctxp)
{
    static constexpr uint32_t mbits = 6u;
    static constexpr uint32_t mask  = 0xfc000000u; // 0b11111100000000000000000000000000
    static constexpr uint32_t rmask = 0x03ffffffu; // 0b00000011111111111111111111111111
    static constexpr uint32_t op_b  = 0x14000000u; // "b"  ADDR_PCREL26
    static constexpr uint32_t op_bl = 0x94000000u; // "bl" ADDR_PCREL26

    const uint32_t ins = *(*inpp);
    const uint32_t opc = ins & mask;
    switch (opc) {
        case op_b:
        case op_bl:
        {
            intptr_t current_idx  = ctxp->get_and_set_current_index(*inpp, *outpp);
            int64_t absolute_addr = reinterpret_cast<int64_t>(*inpp) + (static_cast<int32_t>(ins << mbits) >> (mbits - 2u)); // sign-extended
            int64_t new_pc_offset = static_cast<int64_t>(absolute_addr - reinterpret_cast<int64_t>(*outpp)) >> 2; // shifted
            bool special_fix_type = ctxp->is_in_fixing_range(absolute_addr);
            // whether the branch should be converted to absolute jump
            if (!special_fix_type && llabs(new_pc_offset) >= (rmask >> 1)) {
                bool b_aligned = (reinterpret_cast<uint64_t>(*outpp + 2) & 7u) == 0u;
                if (opc == op_b) {
                    if (b_aligned != true) {
                        (*outpp)[0] = A64_NOP;
                        ctxp->reset_current_ins(current_idx, ++(*outpp));
                    } //if
                    (*outpp)[0] = 0x58000051u; // LDR X17, #0x8
                    (*outpp)[1] = 0xd61f0220u; // BR X17
                    memcpy(*outpp + 2, &absolute_addr, sizeof(absolute_addr));
                    *outpp += 4;
                } else {
                    if (b_aligned == true) {
                        (*outpp)[0] = A64_NOP;
                        ctxp->reset_current_ins(current_idx, ++(*outpp));
                    } //if
                    (*outpp)[0] = 0x58000071u; // LDR X17, #12
                    (*outpp)[1] = 0x1000009eu; // ADR X30, #16
                    (*outpp)[2] = 0xd61f0220u; // BR X17
                    memcpy(*outpp + 3, &absolute_addr, sizeof(absolute_addr));
                    *outpp += 5;
                } //if
            } else {
                if (special_fix_type) {
                    intptr_t ref_idx = ctxp->get_ref_ins_index(absolute_addr);
                    if (ref_idx <= current_idx) {
                        new_pc_offset = static_cast<int64_t>(ctxp->dat[ref_idx].ins - reinterpret_cast<int64_t>(*outpp)) >> 2;
                    } else {
                        ctxp->insert_fix_map(ref_idx, *outpp, 0u, rmask);
                        new_pc_offset = 0;
                    } //if
                } //if

                (*outpp)[0] = opc | (new_pc_offset & ~mask);
                ++(*outpp);
            } //if

            ++(*inpp);
            return ctxp->process_fix_map(current_idx), true;
        }
    }
    return false;
}

//-------------------------------------------------------------------------

static bool __fix_cond_comp_test_branch(instruction inpp, instruction outpp, context *ctxp)
{
    static constexpr uint32_t lsb     = 5u;
    static constexpr uint32_t lmask01 = 0xff00001fu; // 0b11111111000000000000000000011111
    static constexpr uint32_t mask0   = 0xff000010u; // 0b11111111000000000000000000010000
    static constexpr uint32_t op_bc   = 0x54000000u; // "b.c"  ADDR_PCREL19
    static constexpr uint32_t mask1   = 0x7f000000u; // 0b01111111000000000000000000000000
    static constexpr uint32_t op_cbz  = 0x34000000u; // "cbz"  Rt, ADDR_PCREL19
    static constexpr uint32_t op_cbnz = 0x35000000u; // "cbnz" Rt, ADDR_PCREL19
    static constexpr uint32_t lmask2  = 0xfff8001fu; // 0b11111111111110000000000000011111
    static constexpr uint32_t mask2   = 0x7f000000u; // 0b01111111000000000000000000000000
    static constexpr uint32_t op_tbz  = 0x36000000u; // 0b00110110000000000000000000000000 "tbz"  Rt, BIT_NUM, ADDR_PCREL14
    static constexpr uint32_t op_tbnz = 0x37000000u; // 0b00110111000000000000000000000000 "tbnz" Rt, BIT_NUM, ADDR_PCREL14

    const uint32_t ins = *(*inpp);
    uint32_t     lmask = lmask01;
    if ((ins & mask0) != op_bc) {
        uint32_t opc   = ins & mask1;
        if (opc != op_cbz && opc != op_cbnz) {
            opc = ins & mask2;
            if (opc != op_tbz && opc != op_tbnz) {
                return false;
            } //if
            lmask = lmask2;
        } //if
    } //if

    intptr_t current_idx  = ctxp->get_and_set_current_index(*inpp, *outpp);
    unsigned immediate_bits = lmask == lmask2 ? 14u : 19u;
    int64_t absolute_addr = reinterpret_cast<int64_t>(*inpp)
            + __signed_immediate((ins & ~lmask) >> lsb, immediate_bits) * 4;
    int64_t new_pc_offset = static_cast<int64_t>(absolute_addr - reinterpret_cast<int64_t>(*outpp)) >> 2; // shifted
    bool special_fix_type = ctxp->is_in_fixing_range(absolute_addr);
    if (!special_fix_type && llabs(new_pc_offset) >= (~lmask >> (lsb + 1))) {
        if ((reinterpret_cast<uint64_t>(*outpp + 4) & 7u) != 0u) {
            (*outpp)[0] = A64_NOP;
            ctxp->reset_current_ins(current_idx, ++(*outpp));
        } //if
        (*outpp)[0] = (((8u >> 2u) << lsb) & ~lmask) | (ins & lmask); // B.C #0x8
        (*outpp)[1] = 0x14000005u; // B #0x14
        (*outpp)[2] = 0x58000051u; // LDR X17, #0x8
        (*outpp)[3] = 0xd61f0220u; // BR X17
        memcpy(*outpp + 4, &absolute_addr, sizeof(absolute_addr));
        *outpp += 6;
    } else {
        if (special_fix_type) {
            intptr_t ref_idx = ctxp->get_ref_ins_index(absolute_addr);
            if (ref_idx <= current_idx) {
                new_pc_offset = static_cast<int64_t>(ctxp->dat[ref_idx].ins - reinterpret_cast<int64_t>(*outpp)) >> 2;
            } else {
                ctxp->insert_fix_map(ref_idx, *outpp, lsb, ~lmask);
                new_pc_offset = 0;
            } //if
        } //if

        (*outpp)[0] = ((static_cast<uint32_t>(new_pc_offset) << lsb) & ~lmask) | (ins & lmask);
        ++(*outpp);
    } //if

    ++(*inpp);
    return ctxp->process_fix_map(current_idx), true;
}

//-------------------------------------------------------------------------

static bool __fix_loadlit(instruction inpp, instruction outpp, context *ctxp)
{
    const uint32_t ins = *(*inpp);

    // memory prefetch("prfm"), just skip it
    // http://infocenter.arm.com/help/topic/com.arm.doc.100069_0608_00_en/pge1427897420050.html
    if ((ins & 0xff000000u) == 0xd8000000u) {
        ctxp->process_fix_map(ctxp->get_and_set_current_index(*inpp, *outpp));
        ++(*inpp);
        return true;
    } //if

    static constexpr uint32_t lsb        = 5u;
    static constexpr uint32_t mask_30    = 0x40000000u; // 0b01000000000000000000000000000000
    static constexpr uint32_t mask_31    = 0x80000000u; // 0b10000000000000000000000000000000
    static constexpr uint32_t lmask      = 0xff00001fu; // 0b11111111000000000000000000011111
    static constexpr uint32_t mask_ldr   = 0xbf000000u; // 0b10111111000000000000000000000000
    static constexpr uint32_t op_ldr     = 0x18000000u; // 0b00011000000000000000000000000000 "LDR Wt/Xt, label" | ADDR_PCREL19
    static constexpr uint32_t mask_ldrv  = 0x3f000000u; // 0b00111111000000000000000000000000
    static constexpr uint32_t op_ldrv    = 0x1c000000u; // 0b00011100000000000000000000000000 "LDR St/Dt/Qt, label" | ADDR_PCREL19
    static constexpr uint32_t mask_ldrsw = 0xff000000u; // 0b11111111000000000000000000000000
    static constexpr uint32_t op_ldrsw   = 0x98000000u; // "LDRSW Xt, label" | ADDR_PCREL19 | load register signed word
    // LDR S0, #0 | 0b00011100000000000000000000000000 | 32-bit
    // LDR D0, #0 | 0b01011100000000000000000000000000 | 64-bit
    // LDR Q0, #0 | 0b10011100000000000000000000000000 | 128-bit
    // INVALID    | 0b11011100000000000000000000000000 | may be 256-bit

    uint32_t  mask     = mask_ldr;
    uintptr_t faligned = (ins & mask_30) ? 7u : 3u;
    if ((ins & mask_ldr) != op_ldr) {
        mask = mask_ldrv;
        if (faligned != 7u)
            faligned = (ins & mask_31) ? 15u : 3u;
        if ((ins & mask_ldrv) != op_ldrv) {
            if ((ins & mask_ldrsw) != op_ldrsw) {
                return false;
            } //if
            mask     = mask_ldrsw;
            faligned = 7u;
        } //if
    } //if

    intptr_t current_idx  = ctxp->get_and_set_current_index(*inpp, *outpp);
    int64_t absolute_addr = reinterpret_cast<int64_t>(*inpp)
            + __signed_immediate((ins >> lsb) & 0x7ffffu, 19u) * 4;
    int64_t new_pc_offset = static_cast<int64_t>(absolute_addr - reinterpret_cast<int64_t>(*outpp)) >> 2; // shifted
    bool special_fix_type = ctxp->is_in_fixing_range(absolute_addr);
    // literal 与原前导指令重叠，或超过 imm19 范围时，沿用已有数据快照语义。
    if (special_fix_type || (llabs(new_pc_offset) + (faligned + 1u - 4u) / 4u) >= (~lmask >> (lsb + 1))) {
        while ((reinterpret_cast<uint64_t>(*outpp + 2) & faligned) != 0u) {
            *(*outpp)++ = A64_NOP;
        }
        ctxp->reset_current_ins(current_idx, *outpp);

        uint32_t ns = static_cast<uint32_t>((faligned + 1) / sizeof(uint32_t));
        (*outpp)[0] = (((8u >> 2u) << lsb) & ~mask) | (ins & lmask); // LDR #0x8
        (*outpp)[1] = 0x14000001u + ns; // B #0xc
        memcpy(*outpp + 2, reinterpret_cast<void *>(absolute_addr), faligned + 1);
        *outpp += 2 + ns;
    } else {
        faligned >>= 2; // new_pc_offset is shifted and 4-byte aligned
        while ((new_pc_offset & faligned) != 0) {
            *(*outpp)++   = A64_NOP;
            new_pc_offset = static_cast<int64_t>(absolute_addr - reinterpret_cast<int64_t>(*outpp)) >> 2;
        }
        ctxp->reset_current_ins(current_idx, *outpp);

        (*outpp)[0] = ((static_cast<uint32_t>(new_pc_offset) << lsb) & ~mask) | (ins & lmask);
        ++(*outpp);
    } //if

    ++(*inpp);
    return ctxp->process_fix_map(current_idx), true;
}

//-------------------------------------------------------------------------

static bool __fix_pcreladdr(instruction inpp, instruction outpp, context *ctxp)
{
    // Load a PC-relative address into a register
    // http://infocenter.arm.com/help/topic/com.arm.doc.100069_0608_00_en/pge1427897645644.html
    static constexpr uint32_t lsb     = 5u;
    static constexpr uint32_t mask    = 0x9f000000u; // 0b10011111000000000000000000000000
    static constexpr uint32_t rmask   = 0x0000001fu; // 0b00000000000000000000000000011111
    static constexpr uint32_t lmask   = 0xff00001fu; // 0b11111111000000000000000000011111
    static constexpr uint32_t fmask   = 0x00ffffffu; // 0b00000000111111111111111111111111
    static constexpr uint32_t max_val = 0x001fffffu; // 0b00000000000111111111111111111111
    static constexpr uint32_t op_adr  = 0x10000000u; // "adr"  Rd, ADDR_PCREL21
    static constexpr uint32_t op_adrp = 0x90000000u; // "adrp" Rd, ADDR_ADRP

    const uint32_t ins = *(*inpp);
    intptr_t current_idx;
    switch (ins & mask) {
        case op_adr:
        {
            current_idx           = ctxp->get_and_set_current_index(*inpp, *outpp);
            int64_t absolute_addr = reinterpret_cast<int64_t>(*inpp) + __address_immediate(ins);
            int64_t new_pc_offset = static_cast<int64_t>(absolute_addr - reinterpret_cast<int64_t>(*outpp));
            bool special_fix_type = ctxp->is_in_fixing_range(absolute_addr);
            if (!special_fix_type && llabs(new_pc_offset) >= (max_val >> 1)) {
                if ((reinterpret_cast<uint64_t>(*outpp + 2) & 7u) != 0u) {
                    (*outpp)[0] = A64_NOP;
                    ctxp->reset_current_ins(current_idx, ++(*outpp));
                } //if

                (*outpp)[0] = 0x58000000u | (((8u >> 2u) << lsb) & ~mask) | (ins & rmask); // LDR #0x8
                (*outpp)[1] = 0x14000003u; // B #0xc
                memcpy(*outpp + 2, &absolute_addr, sizeof(absolute_addr));
                *outpp += 4;
            } else {
                if (special_fix_type) {
                    intptr_t ref_idx = ctxp->get_ref_ins_index(absolute_addr & ~3ull);
                    if (ref_idx <= current_idx) {
                        new_pc_offset = static_cast<int64_t>(ctxp->dat[ref_idx].ins - reinterpret_cast<int64_t>(*outpp));
                    } else {
                        ctxp->insert_fix_map(ref_idx, *outpp, lsb, fmask);
                        new_pc_offset = 0;
                    } //if
                } //if

                // the lsb_bytes will never be changed, so we can use lmask to keep it
                (*outpp)[0] = ((static_cast<uint32_t>(new_pc_offset) << (lsb - 2u)) & fmask) | (ins & lmask);
                ++(*outpp);
            } //if
        }
            break;
        case op_adrp:
        {
            current_idx           = ctxp->get_and_set_current_index(*inpp, *outpp);
            int64_t absolute_addr = (reinterpret_cast<int64_t>(*inpp) & ~0xfffll)
                    + __address_immediate(ins) * 4096;
            // ADRP 的结果是原代码页地址，即使落在被搬运窗口内也不能相对跳板重算。
            if ((reinterpret_cast<uint64_t>(*outpp + 2) & 7u) != 0u) {
                (*outpp)[0] = A64_NOP;
                ctxp->reset_current_ins(current_idx, ++(*outpp));
            }
            (*outpp)[0] = 0x58000000u | (((8u >> 2u) << lsb) & ~mask) | (ins & rmask);
            (*outpp)[1] = 0x14000003u;
            memcpy(*outpp + 2, &absolute_addr, sizeof(absolute_addr));
            *outpp += 4;
        }
            break;
        default:
            return false;
    }

    ctxp->process_fix_map(current_idx);
    ++(*inpp);
    return true;
}

//-------------------------------------------------------------------------

static void __fix_instructions(uint32_t *__restrict inp, int32_t count, uint32_t *__restrict outp)
{
    context ctx;
    ctx.basep = reinterpret_cast<int64_t>(inp);
    ctx.endp  = reinterpret_cast<int64_t>(inp + count);
    memset(ctx.dat, 0, sizeof(ctx.dat));
    static_assert(sizeof(ctx.dat) / sizeof(ctx.dat[0]) == A64_MAX_INSTRUCTIONS,
                  "please use A64_MAX_INSTRUCTIONS!");

    uint32_t *const outp_base = outp;

    while (--count >= 0) {
        if (__fix_branch_imm(&inp, &outp, &ctx)) continue;
        if (__fix_cond_comp_test_branch(&inp, &outp, &ctx)) continue;
        if (__fix_loadlit(&inp, &outp, &ctx)) continue;
        if (__fix_pcreladdr(&inp, &outp, &ctx)) continue;

        // without PC-relative offset
        ctx.process_fix_map(ctx.get_and_set_current_index(inp, outp));
        *(outp++) = *(inp++);
    }

    static constexpr uint_fast64_t mask = 0x03ffffffu; // 0b00000011111111111111111111111111
    auto callback  = reinterpret_cast<int64_t>(inp);
    auto pc_offset = static_cast<int64_t>(callback - reinterpret_cast<int64_t>(outp)) >> 2;
    if (llabs(pc_offset) >= static_cast<int64_t>(mask >> 1)) {
        if ((reinterpret_cast<uint64_t>(outp + 2) & 7u) != 0u) {
            outp[0] = A64_NOP;
            ++outp;
        } //if
        outp[0] = 0x58000051u; // LDR X17, #0x8
        outp[1] = 0xd61f0220u; // BR X17
        *reinterpret_cast<int64_t *>(outp + 2) = callback;
        outp += 4;
    } else {
        outp[0] = 0x14000000u | (pc_offset & mask); // "B" ADDR_PCREL26
        ++outp;
    } //if

    const uintptr_t total = (outp - outp_base) * sizeof(uint32_t);
    __flush_cache(outp_base, total); // necessary
}

//-------------------------------------------------------------------------

#if !defined(A64_RELOCATOR_TEST)
#include <cstdio>
#include <vector>
#include <algorithm>
#include <sys/auxv.h>

namespace {
struct CodeMapping { uintptr_t start, end; int protection; };
static pthread_mutex_t hook_lock = PTHREAD_MUTEX_INITIALIZER;
struct HookLock {
    int error = errno;
    HookLock() { pthread_mutex_lock(&hook_lock); }
    ~HookLock() { pthread_mutex_unlock(&hook_lock); errno = error; }
};
static bool branch_reaches(uintptr_t from, uintptr_t to) {
    const auto delta = static_cast<int64_t>(to) - static_cast<int64_t>(from);
    return !(delta & 3) && delta >= -(int64_t(1) << 27) && delta < (int64_t(1) << 27);
}
static std::vector<CodeMapping> code_mappings() {
    std::vector<CodeMapping> result;
    FILE *maps = fopen("/proc/self/maps", "re");
    if (!maps) return result;
    char line[1024], mode[5]; unsigned long start, end;
    while (fgets(line, sizeof(line), maps)) {
        if (sscanf(line, "%lx-%lx %4s", &start, &end, mode) != 3 || end <= start) continue;
        const int protection = (mode[0] == 'r' ? PROT_READ : 0) | (mode[1] == 'w' ? PROT_WRITE : 0) |
                (mode[2] == 'x' ? PROT_EXEC : 0);
        result.push_back({start, end, protection});
    }
    fclose(maps);
    return result;
}
// Never MAP_FIXED: a concurrent loader may occupy a previously observed gap.
// Each installed relay is immutable RX and lives for the process lifetime.
static uint32_t *allocate_near(uintptr_t target, const std::vector<CodeMapping> &maps) {
    const size_t page = runtime_page::size();
    const uintptr_t reach = (uintptr_t(1) << 27) - page;
    const uintptr_t low = target > reach ? target - reach : page;
    const uintptr_t high = target + reach;
    std::vector<uintptr_t> candidates;
    uintptr_t previous = low;
    for (const auto &map : maps) {
        if (map.end <= low) continue;
        const uintptr_t end = std::min(map.start, high);
        const uintptr_t aligned = (previous + page - 1) & ~(page - 1);
        if (end > aligned && end - aligned >= page) {
            const uintptr_t preferred = target & ~(page - 1);
            candidates.push_back(std::max(aligned, std::min(preferred, (end - page) & ~(page - 1))));
        }
        previous = std::max(previous, map.end);
        if (previous >= high) break;
    }
    std::sort(candidates.begin(), candidates.end(), [target](uintptr_t a, uintptr_t b) {
        return llabs(static_cast<int64_t>(a) - static_cast<int64_t>(target)) <
                llabs(static_cast<int64_t>(b) - static_cast<int64_t>(target));
    });
    for (const auto address : candidates) {
        void *page_memory = mmap(reinterpret_cast<void *>(address), page, PROT_READ | PROT_WRITE,
                MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
        if (page_memory == MAP_FAILED) continue;
        auto ptr = reinterpret_cast<uintptr_t>(page_memory);
        if (branch_reaches(target, ptr) && branch_reaches(ptr + 256, target))
            return static_cast<uint32_t *>(page_memory);
        munmap(page_memory, page);
    }
    return nullptr;
}
static bool is_bti(uint32_t instruction) {
    return instruction == 0xd503245fu || instruction == 0xd503249fu || instruction == 0xd50324dfu;
}
static bool mapping_protection(uintptr_t address, int &protection) {
    // BTI in the instruction stream is also valid on an unguarded mapping.
    // Preserve the kernel's actual flags instead of enabling BTI for a whole page
    // merely because one entry contains a landing instruction.
    const auto capabilities = getauxval(AT_HWCAP2);
    if (!(capabilities & ((1UL << 17) | (1UL << 18)))) return true;
    FILE *smaps = fopen("/proc/self/smaps", "re");
    if (!smaps) return false;
    char line[1024], mode[5]; unsigned long start, end;
    bool selected = false, found = false;
    while (fgets(line, sizeof(line), smaps)) {
        if (sscanf(line, "%lx-%lx %4s", &start, &end, mode) == 3) {
            if (selected) break;
            selected = start <= address && address < end;
        } else if (selected && strncmp(line, "VmFlags:", 8) == 0) {
            char *save = nullptr;
            for (char *flag = strtok_r(line + 8, " \t\r\n", &save); flag;
                    flag = strtok_r(nullptr, " \t\r\n", &save)) {
                if (strcmp(flag, "bt") == 0) protection |= 0x10; // PROT_BTI
                if (strcmp(flag, "mt") == 0) protection |= 0x20; // PROT_MTE
            }
            found = true;
            break;
        }
    }
    fclose(smaps);
    return found;
}

static void *install_hook(void *symbol, void *replace, void **published, void *provided, size_t capacity) {
    HookLock lock;
    if (!symbol || !replace || (reinterpret_cast<uintptr_t>(symbol) & 3u) ||
            (reinterpret_cast<uintptr_t>(replace) & 3u)) return nullptr;
    const auto maps = code_mappings();
    auto address = reinterpret_cast<uintptr_t>(symbol);
    const auto mapping = std::find_if(maps.begin(), maps.end(), [address](const CodeMapping &m) {
        return m.start <= address && address + 8 <= m.end && (m.protection & (PROT_READ | PROT_EXEC)) == (PROT_READ | PROT_EXEC);
    });
    if (mapping == maps.end()) return nullptr;
    auto original = static_cast<uint32_t *>(symbol);
    const uint32_t landing = *original;
    const bool pac = landing == 0xd503233fu || landing == 0xd503237fu; // PACIASP / PACIBSP
    const bool bti = is_bti(landing);
    // PACIASP/PACIBSP are also valid BTI call landing pads. Preserve them at
    // the public entry, then undo their LR signing before the replacement.
    if (bti || pac) ++original;
    address = reinterpret_cast<uintptr_t>(original);
    uint32_t *relay = allocate_near(address, maps);
    if (!relay) return nullptr; // No unsafe multi-instruction fallback.
    const size_t page = runtime_page::size();
    // The trampoline starts with BTI c; its relocated instruction and direct return
    // branch are built before any thread can reach the replacement.
    auto trampoline = provided ? static_cast<uint32_t *>(provided) : relay + 8;
    if (provided && ((reinterpret_cast<uintptr_t>(provided) & 3u) ||
            capacity < __trampoline_capacity_bytes(1) + (pac ? 8 : 4))) {
        munmap(relay, page); return nullptr;
    }
    const uintptr_t trampoline_address = reinterpret_cast<uintptr_t>(trampoline);
    const size_t trampoline_capacity = __trampoline_capacity_bytes(1) + (pac ? 8 : 4);
    if (provided && (!branch_reaches(trampoline_address, address + 4) ||
            !branch_reaches(trampoline_address + trampoline_capacity, address + 4))) {
        // The final branch returns inside the original function, not to its
        // landing pad. Keep every possible relocation size within direct reach.
        munmap(relay, page); return nullptr;
    }
    trampoline[0] = 0xd503245fu;
    if (pac) trampoline[1] = landing; // Sign the trampoline caller before the original epilogue authenticates it.
    __fix_instructions(original, 1, trampoline + (pac ? 2 : 1));
    if (provided) __flush_cache(trampoline, __trampoline_capacity_bytes(1) + (pac ? 8 : 4));
    relay[0] = pac ? (landing == 0xd503233fu ? 0xd50323bfu : 0xd50323ffu) : A64_NOP; // AUTIASP / AUTIBSP
    relay[1] = 0x58000071u; // ldr x17, +12
    relay[2] = 0xd61f0220u; // br x17; passes the unsigned incoming LR to the replacement
    relay[3] = A64_NOP; // Keep the pointer naturally aligned.
    *reinterpret_cast<uintptr_t *>(relay + 4) = reinterpret_cast<uintptr_t>(replace);
    __flush_cache(relay, page);
    if (mprotect(relay, page, PROT_READ | PROT_EXEC) != 0) { munmap(relay, page); return nullptr; }
    runtime_page::Span pages;
    if (!runtime_page::span(address, sizeof(uint32_t), page, pages)) { munmap(relay, page); return nullptr; }
    int original_protection = mapping->protection;
    if (!mapping_protection(address, original_protection)) { munmap(relay, page); return nullptr; }
    if (mprotect(reinterpret_cast<void *>(pages.start), pages.length, original_protection | PROT_WRITE) != 0) {
        munmap(relay, page); return nullptr;
    }
    const auto offset = (static_cast<int64_t>(reinterpret_cast<uintptr_t>(relay)) - address) >> 2;
    const uint32_t branch = 0x14000000u | (static_cast<uint32_t>(offset) & 0x03ffffffu);
    if (published) __atomic_store_n(published, static_cast<void *>(trampoline), __ATOMIC_RELEASE);
    // Only one naturally aligned instruction changes. A thread already in a syscall
    // can still return to the original +12 tail; that tail is never overwritten.
    __atomic_store_n(original, branch, __ATOMIC_RELEASE);
    __flush_cache(original, sizeof(uint32_t));
    // Once published, the relay must remain mapped even if restoring permissions fails.
    mprotect(reinterpret_cast<void *>(pages.start), pages.length, original_protection);
    return trampoline;
}
} // namespace

extern "C" {
A64_JNIEXPORT void *A64HookFunctionV(void *symbol, void *replace, void *rwx, uintptr_t rwx_size) {
    return install_hook(symbol, replace, nullptr, rwx, rwx_size);
}
A64_JNIEXPORT void A64HookFunction(void *symbol, void *replace, void **result) {
    if (result) *result = nullptr;
    install_hook(symbol, replace, result, nullptr, 0);
}
}
#endif // !defined(A64_RELOCATOR_TEST)
#endif // defined(__aarch64__) || defined(A64_RELOCATOR_TEST)
