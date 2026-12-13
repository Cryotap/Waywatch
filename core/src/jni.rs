//! Minimal hand-written JNI bridge: byte[] in, byte[] out. No crates.
use std::ffi::c_void;

type JNIEnv = *const *const c_void;
type JByteArray = *mut c_void;

// Indexes into the JNI function table (fixed by the JNI specification).
const GET_ARRAY_LENGTH: usize = 171;
const NEW_BYTE_ARRAY: usize = 176;
const GET_BYTE_ARRAY_REGION: usize = 200;
const SET_BYTE_ARRAY_REGION: usize = 208;

unsafe fn func<T: Copy>(env: *mut JNIEnv, index: usize) -> T {
    let table = *env;
    std::mem::transmute_copy::<*const c_void, T>(&*table.add(index))
}

#[no_mangle]
pub unsafe extern "system" fn Java_app_waywatch_Core_call(
    env: *mut JNIEnv,
    _this: *mut c_void,
    input: JByteArray,
) -> JByteArray {
    let len: unsafe extern "system" fn(*mut JNIEnv, JByteArray) -> i32 = func(env, GET_ARRAY_LENGTH);
    let get: unsafe extern "system" fn(*mut JNIEnv, JByteArray, i32, i32, *mut u8) =
        func(env, GET_BYTE_ARRAY_REGION);
    let new: unsafe extern "system" fn(*mut JNIEnv, i32) -> JByteArray = func(env, NEW_BYTE_ARRAY);
    let set: unsafe extern "system" fn(*mut JNIEnv, JByteArray, i32, i32, *const u8) =
        func(env, SET_BYTE_ARRAY_REGION);

    let n = len(env, input);
    let mut buf = vec![0u8; n as usize];
    get(env, input, 0, n, buf.as_mut_ptr());
    let out = std::panic::catch_unwind(|| crate::dispatch(&String::from_utf8_lossy(&buf)))
        .unwrap_or_default();
    let arr = new(env, out.len() as i32);
    if !arr.is_null() {
        set(env, arr, 0, out.len() as i32, out.as_ptr());
    }
    arr
}
