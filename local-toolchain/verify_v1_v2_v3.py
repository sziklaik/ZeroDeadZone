#!/usr/bin/env python3
"""Strict structural and crypto validation for Android APK Signature Scheme v2 and v3."""
import hashlib
import struct
import sys
from pathlib import Path
from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding

V2 = 0x7109871a
V3 = 0xf05368c0
RSA256 = 0x0103

def u32(b, i):
    return struct.unpack_from('<I', b, i)[0]

def u64(b, i):
    return struct.unpack_from('<Q', b, i)[0]

def b4(n):
    return struct.pack('<I', n)

def read_lp(b, pos):
    length = u32(b, pos)
    end = pos + 4 + length
    if end > len(b):
        raise ValueError('Out of bounds length prefix')
    return b[pos+4:end], end

def read_singles(data):
    got, pos = [], 0
    while pos < len(data):
        item, pos = read_lp(data, pos)
        got.append(item)
    assert pos == len(data)
    return got

def get_digest(prefix, cd, normalized_eocd):
    chunks = []
    for part in [prefix, cd, normalized_eocd]:
        for k in range(0, len(part), 1048576):
            item = part[k:k+1048576]
            chunks.append(hashlib.sha256(b'\xa5'+b4(len(item))+item).digest())
    return hashlib.sha256(b'\x5a'+b4(len(chunks))+b''.join(chunks)).digest()

def verify(fname, verbose=True):
    data = Path(fname).read_bytes()
    eocd = data.rfind(b'PK\x05\x06', max(0, len(data)-65557))
    if eocd < 0: raise ValueError('No EOCD')
    cd_off = u32(data,eocd+16)
    cd_len = u32(data,eocd+12)
    assert cd_off+cd_len == eocd, 'Bad ZIP central directory'
    assert data[cd_off-16:cd_off] == b'APK Sig Block 42', 'No APK signing magic'
    trailing_size = u64(data,cd_off-24)
    block_start = cd_off-trailing_size-8
    assert u64(data,block_start) == trailing_size
    pairs = {}
    off = block_start+8
    while off < cd_off-24:
        length = u64(data,off)
        assert length > 4 and off+8+length <= cd_off-24
        ident = u32(data,off+8)
        assert ident not in pairs
        pairs[ident] = data[off+12:off+8+length]
        off += 8+length
    assert off == cd_off-24
    assert V2 in pairs and V3 in pairs
    normalized_end = bytearray(data[eocd:])
    struct.pack_into('<I',normalized_end,16,block_start)
    expected = get_digest(data[:block_start],data[cd_off:eocd],bytes(normalized_end))
    fps = []
    for scheme_id, scheme_name in [(V2,'v2'),(V3,'v3')]:
        val = pairs[scheme_id]
        signers_blob, pointer = read_lp(val,0)
        assert pointer == len(val)
        signers = read_singles(signers_blob)
        assert len(signers) == 1
        signer = signers[0]
        signed_data, p = read_lp(signer,0)
        if scheme_id == V3:
            min_sdk = u32(signer,p)
            max_sdk = u32(signer,p+4)
            p+=8
            assert min_sdk==28 and max_sdk==0x7fffffff
        signatures_blob,p = read_lp(signer,p)
        public_spki,p = read_lp(signer,p)
        assert p == len(signer)
        sig_records = read_singles(signatures_blob)
        assert len(sig_records) == 1
        assert u32(sig_records[0],0) == RSA256
        sig_bytes, sp = read_lp(sig_records[0],4)
        assert sp==len(sig_records[0])
        digests_blob,dp = read_lp(signed_data,0)
        certs_blob,dp = read_lp(signed_data,dp)
        if scheme_id==V3:
            assert u32(signed_data,dp)==min_sdk and u32(signed_data,dp+4)==max_sdk
            dp+=8
        attrs,dp = read_lp(signed_data,dp)
        assert not attrs and dp==len(signed_data)
        digests = read_singles(digests_blob)
        assert len(digests)==1 and u32(digests[0],0)==RSA256
        content_digest, p = read_lp(digests[0],4)
        assert p == len(digests[0])
        assert content_digest==expected, f'{scheme_name}: digest mismatch'
        certs = read_singles(certs_blob)
        assert len(certs)==1
        cert = x509.load_der_x509_certificate(certs[0])
        cert_pub = cert.public_key().public_bytes(serialization.Encoding.DER,serialization.PublicFormat.SubjectPublicKeyInfo)
        assert public_spki == cert_pub
        cert.public_key().verify(sig_bytes,signed_data,padding.PKCS1v15(),hashes.SHA256())
        fp = cert.fingerprint(hashes.SHA256()).hex()
        assert fp == 'a40da80a59d170caa950cf15c18c454d47a39b26989d8b640ecd745ba71bf5dc', f'{scheme_name}: signer mismatch'
        fps.append(fp)
        if verbose: print(f'{scheme_name}: true, RSA-PKCS1-SHA256, cert SHA256 {fp}, signed SDK range {min_sdk if scheme_id==V3 else "24+"}')
    assert len(set(fps)) == 1
    return {'v2':True,'v3':True,'certificate':fps[0],'block_bytes':cd_off-block_start}

if __name__=='__main__':
    out = verify(sys.argv[1]);print('APK signature block verified:',out)
