use crate::{catalog::Song, media};
use data_encoding::BASE64;
use image::{imageops::FilterType, ImageEncoder, RgbImage};
use ratatui::layout::Rect;
use std::{
    collections::{HashMap, HashSet},
    io::{self, Write},
    path::PathBuf,
    sync::{
        mpsc::{self, Receiver, Sender},
        Arc,
    },
    thread,
};

#[derive(Clone, PartialEq, Eq, Hash)]
enum Key {
    Local(PathBuf),
    Remote(String),
    Metadata(String, String, u64),
}

impl Key {
    fn for_song(song: &Song) -> Option<Self> {
        if let Some(path) = &song.file {
            Some(Self::Local(path.clone()))
        } else if !song.art.is_empty() {
            Some(Self::Remote(song.art.clone()))
        } else if !song.video.is_empty() {
            Some(Self::Remote(song.video.clone()))
        } else if !song.artist.is_empty() && !song.title.is_empty() {
            Some(Self::Metadata(
                song.artist.clone(),
                song.title.clone(),
                song.seconds,
            ))
        } else {
            None
        }
    }
}

fn native_terminal() -> bool {
    use std::env::var;
    if let Ok(mode) = var("OPENTUNES_GRAPHICS") {
        return mode == "kitty";
    }
    if var("TMUX").is_ok() || var("STY").is_ok() || cfg!(test) {
        return false;
    }
    var("KITTY_WINDOW_ID").is_ok()
        || var("GHOSTTY_RESOURCES_DIR").is_ok()
        || var("KONSOLE_VERSION")
            .ok()
            .and_then(|s| s.parse::<u32>().ok())
            .is_some_and(|v| v >= 230800)
        || matches!(var("TERM_PROGRAM").as_deref(), Ok("ghostty" | "WezTerm"))
        || matches!(var("TERM").as_deref(), Ok("xterm-kitty" | "xterm-ghostty"))
}

struct Cover {
    pixels: RgbImage,
    png: Option<Arc<String>>,
}
impl Cover {
    fn load(song: &Song, native: bool) -> Option<Self> {
        let bytes = media::artwork(song).ok().or_else(|| {
            if song.artist.is_empty() || song.artist == "Local audio" || song.title.is_empty() {
                return None;
            }
            let matched = crate::catalog::music_match(song, &Default::default()).ok()?;
            if song.video == matched.video && song.art == matched.art {
                return None;
            }
            media::artwork(&matched).ok()
        })?;
        let image = image::load_from_memory(&bytes).ok()?;
        let pixels = image
            .resize_to_fill(224, 224, FilterType::Lanczos3)
            .into_rgb8();
        let png = native
            .then(|| {
                let mut data = Vec::new();
                image::codecs::png::PngEncoder::new(&mut data)
                    .write_image(
                        &pixels,
                        pixels.width(),
                        pixels.height(),
                        image::ExtendedColorType::Rgb8,
                    )
                    .ok()?;
                Some(Arc::new(BASE64.encode(&data)))
            })
            .flatten();
        Some(Self { pixels, png })
    }
}

#[derive(Clone)]
struct Placement {
    rect: Rect,
    data: Arc<String>,
}
impl Placement {
    fn send(&self, out: &mut impl Write, id: usize) -> io::Result<()> {
        let r = self.rect;
        write!(out, "\x1b[{};{}H", r.y + 1, r.x + 1)?;
        let mut chunks = self.data.as_bytes().chunks(4096).peekable();
        let mut first = true;
        while let Some(chunk) = chunks.next() {
            write!(out, "\x1b_G")?;
            if first {
                write!(
                    out,
                    "a=T,f=100,i={id},p=1,c={},r={},C=1,z=1,",
                    r.width, r.height
                )?;
                first = false;
            }
            write!(out, "q=2,m={};", usize::from(chunks.peek().is_some()))?;
            out.write_all(chunk)?;
            out.write_all(b"\x1b\\")?;
        }
        Ok(())
    }
}

// Fixed placement slots let us remove only our own images on scroll/exit.
// Quiet packets suppress terminal replies which would otherwise reach the key handler.
#[derive(Default)]
struct Graphics {
    visible: Vec<Option<Placement>>,
    next: Vec<Placement>,
}
impl Graphics {
    fn flush(&mut self, out: &mut impl Write) -> io::Result<()> {
        let mut commands = Vec::new();
        // Preserve the IDs of images already on screen, even if a slow
        // earlier row just loaded. Delete outdated placements before drawing.
        for (slot, old) in self.visible.iter_mut().enumerate() {
            let Some(image) = old else { continue };
            if let Some(i) = self
                .next
                .iter()
                .position(|new| new.rect == image.rect && Arc::ptr_eq(&new.data, &image.data))
            {
                self.next.swap_remove(i);
            } else {
                let id = 100_000 + slot;
                write!(commands, "\x1b_Ga=d,d=I,i={id},q=2;\x1b\\")?;
                *old = None;
            }
        }
        for placement in self.next.drain(..) {
            let slot = self
                .visible
                .iter()
                .position(Option::is_none)
                .unwrap_or(self.visible.len());
            placement.send(&mut commands, 100_000 + slot)?;
            if slot == self.visible.len() {
                self.visible.push(None)
            }
            self.visible[slot] = Some(placement);
        }
        if !commands.is_empty() {
            out.write_all(b"\x1b7")?;
            out.write_all(&commands)?;
            out.write_all(b"\x1b8")?;
            out.flush()?;
        }

        Ok(())
    }
}

pub struct Covers {
    images: HashMap<Key, (usize, Option<Cover>)>,
    pending: HashSet<Key>,
    tx: Sender<(Key, Option<Cover>)>,
    rx: Receiver<(Key, Option<Cover>)>,
    frame: usize,
    native: bool,
    graphics: Graphics,
}
impl Covers {
    pub fn new() -> Self {
        let (tx, rx) = mpsc::channel();
        Self {
            images: HashMap::new(),
            pending: HashSet::new(),
            tx,
            rx,
            frame: 0,
            native: native_terminal(),
            graphics: Graphics::default(),
        }
    }
    pub fn refresh_local(&mut self) {
        self.images.retain(|key, _| !matches!(key, Key::Local(_)));
    }
    pub fn begin_frame(&mut self) {
        self.graphics.next.clear();
        self.frame += 1;
        while let Ok((key, image)) = self.rx.try_recv() {
            self.pending.remove(&key);
            if self.images.len() >= 80 {
                if let Some(old) = self
                    .images
                    .iter()
                    .min_by_key(|(_, v)| v.0)
                    .map(|(k, _)| k.clone())
                {
                    self.images.remove(&old);
                }
            }
            self.images.insert(key, (self.frame, image));
        }
    }
    pub fn flush(&mut self, hide: bool) -> io::Result<()> {
        if hide {
            self.graphics.next.clear()
        }
        self.graphics.flush(&mut io::stdout().lock())
    }
    pub fn placements(&self) -> impl Iterator<Item = Rect> + '_ {
        self.graphics.next.iter().map(|p| p.rect)
    }
    pub fn place(&mut self, song: &Song, rect: Rect) -> bool {
        let Some(key) = Key::for_song(song) else {
            return false;
        };
        if let Some((
            used,
            Some(Cover {
                png: Some(data), ..
            }),
        )) = self.images.get_mut(&key)
        {
            *used = self.frame;
            self.graphics.next.push(Placement {
                rect,
                data: data.clone(),
            });
            return true;
        }
        false
    }
    pub fn get(&mut self, song: &Song) -> Option<&RgbImage> {
        let key = Key::for_song(song)?;
        if self.images.get(&key).is_some_and(|(frame, image)| {
            image.is_none() && self.frame.saturating_sub(*frame) > 240
        }) {
            self.images.remove(&key);
        }
        if let Some((used, image)) = self.images.get_mut(&key) {
            let cover = image.as_ref()?;
            *used = self.frame;
            return Some(&cover.pixels);
        }
        if self.pending.len() >= 6 || !self.pending.insert(key.clone()) {
            return None;
        }
        let song = song.clone();
        let tx = self.tx.clone();
        let native = self.native;
        thread::spawn(move || {
            let _ = tx.send((key, Cover::load(&song, native)));
        });
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn native_images_are_quiet_chunked_and_removed() {
        let mut graphics = Graphics::default();
        let place = Placement {
            rect: Rect::new(2, 3, 10, 5),
            data: Arc::new("A".repeat(5200)),
        };
        graphics.next.push(place.clone());
        let mut bytes = vec![];
        graphics.flush(&mut bytes).unwrap();
        let sent = String::from_utf8(bytes).unwrap();
        assert!(
            sent.contains("c=10,r=5,C=1") && sent.contains("q=2,m=1") && sent.contains("q=2,m=0")
        );
        let mut bytes = vec![];
        graphics.next.push(place);
        graphics.flush(&mut bytes).unwrap();
        assert!(bytes.is_empty());
        graphics.flush(&mut bytes).unwrap();
        assert!(String::from_utf8(bytes).unwrap().contains("a=d,d=I"));
    }
}
