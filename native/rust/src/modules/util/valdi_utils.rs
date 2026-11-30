use std::{io::Error, string::FromUtf8Error};

#[derive(Debug, Clone)]
pub struct ModuleTag {
    has_padding: bool,
    buffer: Vec<u8>,
}

impl ModuleTag {
    pub fn new(has_padding: bool, buffer: Vec<u8>) -> ModuleTag {
        ModuleTag {
            has_padding,
            buffer,
        }
    }

    pub fn to_string(&self) -> Result<String, FromUtf8Error> {
        Ok(String::from_utf8(self.buffer.clone())?)
    }

    pub fn get_has_padding(&self) -> bool {
        self.has_padding
    }

    pub fn get_size(&self) -> usize {
        self.buffer.len()
    }

    pub fn get_buffer(&self) -> &Vec<u8> {
        &self.buffer
    }

    pub fn set_buffer(&mut self, buffer: Vec<u8>) {
        self.buffer = buffer;
    }
}

#[derive(Debug, Clone)]
pub struct ValdiModule {
    is_little_endian: bool,
    tags: Vec<(ModuleTag, ModuleTag)>, // file name => file content
}

impl ValdiModule {
    pub fn parse(buffer: Vec<u8>) -> Result<ValdiModule, Error> {
        if buffer.len() < 8 {
            return Err(Error::new(std::io::ErrorKind::InvalidData, "Buffer too small"));
        }
        let mut offset = 0;
        if &buffer[0..4] != &[0x33, 0xc6, 0x00, 0x01] {
            return Err(Error::new(std::io::ErrorKind::InvalidData, "Invalid magic"));
        }
        offset += 4;

        let len_le = u32::from_le_bytes([buffer[4], buffer[5], buffer[6], buffer[7]]) as usize;
        let len_be = u32::from_be_bytes([buffer[4], buffer[5], buffer[6], buffer[7]]) as usize;
        let is_little_endian = if len_le.checked_add(8) == Some(buffer.len()) {
            true
        } else if len_be.checked_add(8) == Some(buffer.len()) {
            false
        } else if buffer.len() >= 12 {
            let first_le = (u32::from_le_bytes([buffer[8], buffer[9], buffer[10], buffer[11]]) & 0x7FFFFFFF) as usize;
            let first_be = (u32::from_be_bytes([buffer[8], buffer[9], buffer[10], buffer[11]]) & 0x7FFFFFFF) as usize;
            first_le < buffer.len() && first_be >= buffer.len()
        } else {
            true
        };

        // skip content length
        offset += 4;
        let mut tags = Vec::new();
        loop {
            if offset >= buffer.len() {
                break;
            }
            if offset + 4 > buffer.len() {
                return Err(Error::new(
                    std::io::ErrorKind::UnexpectedEof,
                    "Truncated Valdi tag length",
                ));
            }
            fn read_u32(buffer: &[u8], offset: &mut usize, is_le: bool) -> Result<(u32, bool), Error> {
                if *offset + 4 > buffer.len() {
                    return Err(Error::new(
                        std::io::ErrorKind::UnexpectedEof,
                        "Truncated Valdi u32",
                    ));
                }
                let bytes = [
                    buffer[*offset],
                    buffer[*offset + 1],
                    buffer[*offset + 2],
                    buffer[*offset + 3],
                ];
                let value = if is_le {
                    u32::from_le_bytes(bytes)
                } else {
                    u32::from_be_bytes(bytes)
                };
                let has_padding = (value & 0x80000000) != 0;
                let tag_size = value & 0x7FFFFFFF;
                *offset += 4;
                Ok((tag_size, has_padding))
            }
            let (tag_size, has_padding) = read_u32(&buffer, &mut offset, is_little_endian)?;
            let tag_size_usize = tag_size as usize;
            let end_offset = offset.checked_add(tag_size_usize).ok_or_else(|| {
                Error::new(std::io::ErrorKind::InvalidData, "Valdi tag size overflow")
            })?;
            if end_offset > buffer.len() {
                return Err(Error::new(
                    std::io::ErrorKind::UnexpectedEof,
                    "Valdi tag payload out of bounds",
                ));
            }
            let tag_buffer = buffer[offset..end_offset].to_vec();
            offset = end_offset;
            let padding = (4 - (tag_size % 4)) % 4;
            if padding != 0 {
                offset = offset.saturating_add(padding as usize);
            }
            tags.push(ModuleTag::new(has_padding, tag_buffer));
        }
        if tags.len() % 2 != 0 {
            return Err(Error::new(
                std::io::ErrorKind::InvalidData,
                "Odd number of Valdi module tags",
            ));
        }
        let tags = tags
            .chunks_exact(2)
            .map(|chunk| (chunk[0].clone(), chunk[1].clone()))
            .collect();
        Ok(ValdiModule {
            is_little_endian,
            tags,
        })
    }

    pub fn to_bytes(&self) -> Vec<u8> {
        let mut tag_buffer = Vec::new();
        fn write_u32(buffer: &mut Vec<u8>, value: u32, has_padding: bool, is_le: bool) {
            let encoded_value = (value & 0x7FFFFFFF) | if has_padding { 0x80000000 } else { 0 };
            if is_le {
                buffer.extend_from_slice(&encoded_value.to_le_bytes());
            } else {
                buffer.extend_from_slice(&encoded_value.to_be_bytes());
            }
        }
        fn write_tag(buffer: &mut Vec<u8>, tag: &ModuleTag, is_le: bool) {
            let padding = (4 - (tag.get_size() % 4)) % 4;
            let has_padding = padding != 0;
            write_u32(buffer, tag.get_size() as u32, has_padding, is_le);
            buffer.extend(tag.get_buffer());
            for _ in 0..padding {
                buffer.push(0);
            }
        }
        for (tag1, tag2) in &self.tags {
            write_tag(&mut tag_buffer, tag1, self.is_little_endian);
            write_tag(&mut tag_buffer, tag2, self.is_little_endian);
        }
        let mut buffer = Vec::new();
        buffer.extend_from_slice(&[0x33, 0xc6, 0x00, 0x01]);
        if self.is_little_endian {
            buffer.extend_from_slice(&(tag_buffer.len() as u32).to_le_bytes());
        } else {
            buffer.extend_from_slice(&(tag_buffer.len() as u32).to_be_bytes());
        }
        buffer.extend(tag_buffer);
        buffer
    }

    pub fn get_tags(&self) -> Vec<(ModuleTag, ModuleTag)> {
        self.tags.clone()
    }

    pub fn set_tags(&mut self, tags: Vec<(ModuleTag, ModuleTag)>) {
        self.tags = tags;
    }
}
