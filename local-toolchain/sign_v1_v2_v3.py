#!/usr/bin/env python3
"""Append Android APK Signature Scheme v2 and v3 blocks to an existing v1-signed APK.

Uses the public AOSP Android testkey. APK content is unchanged; only a
signing block is inserted ahead of the Central Directory and its EOCD
pointer updated. Implements AOSP chunked APK content digest format.
"""
from __future__ import annotations
import argparse
from pathlib import Path
import struct
import hashlib
from cryptography import x509
from cryptography.hazmat.primitives import serialization, hashes
from cryptography.hazmat.primitives.asymmetric import padding

ZIP_EOCD = b'PK\x05\x06'
APK_MAGIC = b'APK Sig Block 42'
V2_ID = 0x7109871A
V3_ID = 0xF05368C0
RSA_PKCS1_SHA256 = 0x0103
CHUNK_SIZE = 1024 * 1024


def le32(n: int) -> bytes:
    return struct.pack('<I', n)


def le64(n: int) -> bytes:
    return struct.pack('<Q', n)


def prefixed(data: bytes) -> bytes:
    return le32(len(data)) + data


def locate_zip(data: bytes):
    eocd = data.rfind(ZIP_EOCD, max(0, len(data) - 65557))
    if eocd < 0 or eocd + 22 > len(data):
        raise ValueError('ZIP EOCD not found')
    if eocd + 22 + struct.unpack_from('<H', data, eocd + 20)[0] != len(data):
        raise ValueError('ZIP EOCD is not at end of file')
    disks = struct.unpack_from('<HH', data, eocd + 4)
    if disks != (0, 0):
        raise ValueError('Split ZIP archives unsupported')
    cdlen, cdoff = struct.unpack_from('<II', data, eocd + 12)
    if cdlen == 0xffffffff or cdoff == 0xffffffff:
        raise ValueError('ZIP64 unsupported')
    if cdoff + cdlen != eocd:
        raise ValueError('ZIP central directory offset mismatch')
    if data[cdoff:cdoff+4] != b'PK\x01\x02':
        raise ValueError('Missing ZIP central directory header')
    return cdoff, eocd


def apk_digest(sections: tuple[bytes, ...]) -> bytes:
    pieces = []
    for section in sections:
        for off in range(0, len(section), CHUNK_SIZE):
            part = section[off:off+CHUNK_SIZE]
            pieces.append(hashlib.sha256(b'\xa5' + le32(len(part)) + part).digest())
    return hashlib.sha256(b'\x5a' + le32(len(pieces)) + b''.join(pieces)).digest()


def signature_pair(scheme_id: int, contents: bytes) -> bytes:
    value = le32(scheme_id) + contents
    return le64(len(value)) + value


def build_scheme(*, scheme: int, digest: bytes, cert_der: bytes, public_key_der: bytes, private_key) -> bytes:
    digest_record = le32(RSA_PKCS1_SHA256) + prefixed(digest)
    digests = prefixed(prefixed(digest_record))
    certs = prefixed(prefixed(cert_der))
    attributes = prefixed(b'')
    if scheme == 2:
        signed_data = digests + certs + attributes
        sdk_outside = b''
    elif scheme == 3:
        sdk_outside = le32(28) + le32(0x7fffffff)
        signed_data = digests + certs + sdk_outside + attributes
    else:
        raise ValueError('Unsupported signature scheme')
    signature = private_key.sign(signed_data, padding.PKCS1v15(), hashes.SHA256())
    sig_record = le32(RSA_PKCS1_SHA256) + prefixed(signature)
    signatures = prefixed(prefixed(sig_record))
    signer = prefixed(signed_data) + sdk_outside + signatures + prefixed(public_key_der)
    return prefixed(prefixed(signer))


def sign_apk(apk: bytes, keyfile: Path, certfile: Path) -> bytes:
    cdoff, eocd = locate_zip(apk)
    before, cd, end = apk[:cdoff], apk[cdoff:eocd], apk[eocd:]
    # Before insertion, the EOCD CD-start pointer is already the value
    # required for calculating the v2/v3 protected digest.
    content_digest = apk_digest((before, cd, end))
    private_key = serialization.load_der_private_key(keyfile.read_bytes(), None)
    certificate = x509.load_pem_x509_certificate(certfile.read_bytes())
    cert_der = certificate.public_bytes(serialization.Encoding.DER)
    public_der = certificate.public_key().public_bytes(
        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo)
    if private_key.public_key().public_bytes(
        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo) != public_der:
        raise ValueError('Signing key does not match certificate')
    block_pairs = (
        signature_pair(V2_ID, build_scheme(scheme=2, digest=content_digest,
            cert_der=cert_der, public_key_der=public_der, private_key=private_key))
        + signature_pair(V3_ID, build_scheme(scheme=3, digest=content_digest,
            cert_der=cert_der, public_key_der=public_der, private_key=private_key))
    )
    footer_size = len(block_pairs) + 24
    block = le64(footer_size) + block_pairs + le64(footer_size) + APK_MAGIC
    assert len(block) == footer_size + 8
    updated_end = bytearray(end)
    struct.pack_into('<I', updated_end, 16, cdoff + len(block))
    signed = before + block + cd + bytes(updated_end)
    cdoff2, _ = locate_zip(signed)
    assert cdoff2 == cdoff + len(block)
    return signed


def main():
    p = argparse.ArgumentParser()
    p.add_argument('input', type=Path)
    p.add_argument('output', type=Path)
    p.add_argument('--key', required=True, type=Path)
    p.add_argument('--cert', required=True, type=Path)
    args = p.parse_args()
    if args.input.resolve() == args.output.resolve():
        raise ValueError('Use a distinct output path')
    args.output.write_bytes(sign_apk(args.input.read_bytes(), args.key, args.cert))
    print('SIGNED', args.output, args.output.stat().st_size)
    print('SHA256', hashlib.sha256(args.output.read_bytes()).hexdigest())

if __name__ == '__main__':
    main()
