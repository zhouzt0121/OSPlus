//! Compressed frame timeline codec (frame_chunk.data).
//!
//! Format v1: `[0x01] zlib-deflate( varint(first_us) , { varint((delta_us << 1) | boundary) }* )`
//! Matches Kotlin `Deflater` / `Inflater` (zlib wrapper, not raw deflate).

use std::io::{Read, Write};

use flate2::read::ZlibDecoder;
use flate2::write::ZlibEncoder;
use flate2::Compression;

use crate::frame::math::IDLE_GAP_NS;

const VERSION: u8 = 1;

pub fn encode(present_ns: &[i64], boundary: &[bool]) -> Vec<u8> {
    assert_eq!(present_ns.len(), boundary.len());
    let mut raw: Vec<u8> = Vec::with_capacity(present_ns.len() * 2 + 16);
    let mut prev_us = 0i64;
    for (i, &ns) in present_ns.iter().enumerate() {
        let us = ns / 1000;
        if i == 0 {
            write_varint(&mut raw, us);
            write_varint(&mut raw, if boundary[0] { 1 } else { 0 });
        } else {
            let d = (us - prev_us).max(0);
            write_varint(&mut raw, (d << 1) | if boundary[i] { 1 } else { 0 });
        }
        prev_us = us;
    }

    let mut out = Vec::with_capacity(raw.len() / 2 + 16);
    out.push(VERSION);
    {
        let mut enc = ZlibEncoder::new(&mut out, Compression::best());
        enc.write_all(&raw).expect("zlib write");
        enc.finish().expect("zlib finish");
    }
    out
}

pub fn decode(blob: &[u8]) -> (Vec<i64>, Vec<bool>) {
    if blob.is_empty() || blob[0] != VERSION {
        return (Vec::new(), Vec::new());
    }
    let mut raw = Vec::new();
    {
        let mut dec = ZlibDecoder::new(&blob[1..]);
        if dec.read_to_end(&mut raw).is_err() {
            return (Vec::new(), Vec::new());
        }
    }
    if raw.is_empty() {
        return (Vec::new(), Vec::new());
    }
    let mut pos = 0usize;
    let mut ts = Vec::new();
    let mut bd = Vec::new();
    let Some(mut us) = read_varint(&raw, &mut pos) else {
        return (Vec::new(), Vec::new());
    };
    let Some(b0) = read_varint(&raw, &mut pos) else {
        return (Vec::new(), Vec::new());
    };
    ts.push(us * 1000);
    bd.push(b0 == 1);
    while pos < raw.len() {
        let Some(v) = read_varint(&raw, &mut pos) else {
            break;
        };
        us += v >> 1;
        ts.push(us * 1000);
        bd.push((v & 1) == 1);
    }
    (ts, bd)
}

/// Restore valid frame times (ms), skipping boundaries and idle gaps.
pub fn frame_times_ms(present_ns: &[i64], boundary: &[bool]) -> Vec<f32> {
    let mut out = Vec::new();
    for i in 1..present_ns.len() {
        if boundary.get(i).copied().unwrap_or(false) {
            continue;
        }
        let d = present_ns[i] - present_ns[i - 1];
        if d > 0 && d <= IDLE_GAP_NS {
            out.push(d as f32 / 1e6);
        }
    }
    out
}

fn write_varint(out: &mut Vec<u8>, mut value: i64) {
    while (value & !0x7f) != 0 {
        out.push(((value & 0x7f) | 0x80) as u8);
        value >>= 7;
    }
    out.push(value as u8);
}

fn read_varint(bytes: &[u8], pos: &mut usize) -> Option<i64> {
    let mut shift = 0;
    let mut result = 0i64;
    while *pos < bytes.len() {
        let x = bytes[*pos] as i64;
        *pos += 1;
        result |= (x & 0x7f) << shift;
        if x & 0x80 == 0 {
            return Some(result);
        }
        shift += 7;
        if shift > 63 {
            return None;
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn roundtrip_and_frame_times() {
        let present = vec![1_000_000_000i64, 1_008_333_333, 1_016_666_666, 2_100_000_000];
        let boundary = vec![true, false, false, true];
        let blob = encode(&present, &boundary);
        assert_eq!(blob[0], 1);
        let (ts, bd) = decode(&blob);
        assert_eq!(ts.len(), present.len());
        assert_eq!(bd, boundary);
        for (a, b) in ts.iter().zip(present.iter()) {
            assert_eq!(a / 1000, b / 1000);
        }
        let fts = frame_times_ms(&ts, &bd);
        assert_eq!(fts.len(), 2);
        assert!((fts[0] - 8.333333).abs() < 0.01);
    }
}
