/*
 * Copyright 2026 Davils
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#include "konnect/ipc/core/transport/windows/SidText.h"

#include "konnect/native/NativeResult.h"
#include "konnect/native/windows/LocalMemory.h"
#include "konnect/native/windows/Win32Result.h"

#include <algorithm>
#include <cstdint>
#include <cwchar>
#include <sddl.h>

namespace konnect::ipc::core::transport::windows {

using native::DirectBuffer;
using native::NativeResult;
using native::windows::LocalMemory;
using native::windows::Win32Result;

jlong SidText::write(PSID sid, const DirectBuffer& target) noexcept {
    LocalMemory text;
    if (ConvertSidToStringSidW(sid, reinterpret_cast<LPWSTR*>(text.receive())) == FALSE) {
        return Win32Result::lastError();
    }
    auto const* const characters = static_cast<const wchar_t*>(text.get());
    auto const length = static_cast<jlong>(std::wcslen(characters));
    if (!target.fits((length + 1) * static_cast<jlong>(sizeof(wchar_t)))) {
        return NativeResult::error(ERROR_INSUFFICIENT_BUFFER);
    }
    std::copy_n(characters, length, static_cast<wchar_t*>(target.data()));
    return NativeResult::of(static_cast<std::uint32_t>(length));
}

}
