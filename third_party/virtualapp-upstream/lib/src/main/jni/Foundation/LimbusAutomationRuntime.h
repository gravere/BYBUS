#pragma once
#include <string>
#include <cstdint>
#include <vector>
#include "LimbusRuntimeSymbols.h"

namespace limbus_automation {
// Configured only for the authorized Limbus guest; observation is opt-in and has a lease.
void configure(bool available);
void refresh_mod_resources();
void request_frame_limit(int limit);
void background_audio(bool muted);
void battle_feature_flags(int flags,const std::vector<int32_t> &rules);
void initialize(const limbus_runtime::Symbols &symbols);
void request_observation(int lease_millis, int target_id, int endpoint_id);
// Positive lease briefly defers capture; -1 reads atomics; 0 releases the lease.
int64_t link_point(int64_t capture,int controller,int round,int action,int rect,int64_t min_frame);
int64_t input_frame(int lease_millis);
std::string snapshot();
}
