#pragma once

// Audio bridge transaction. Stage() must return with the replacement silent.
// The original start is called exactly once, including all failure paths.
namespace limbus_voice_transaction {
enum class Status { Stock, StagedStock, Replaced, StartFailed, UnpauseFailed };

struct Result {
    int originalResult;
    Status status;
};

template<class Adapter>
Result start(Adapter &a) {
    if (!a.stagePaused()) return {a.startOriginal(), Status::Stock};
    if (!a.muteOriginal()) {
        a.restoreOriginal();
        a.discardReplacement();
        return {a.startOriginal(), Status::StagedStock};
    }
    const int original = a.startOriginal();
    if (original != 0) {
        a.restoreOriginal();
        a.discardReplacement();
        return {original, Status::StartFailed};
    }
    if (!a.unpauseReplacement()) {
        a.restoreOriginal();
        a.discardReplacement();
        return {original, Status::UnpauseFailed};
    }
    return {original, Status::Replaced};
}
}
