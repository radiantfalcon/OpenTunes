use crate::app::{Action, App, Page, PAGES};
use crate::catalog::Song;
use crossterm::event::KeyCode as K;
use ratatui::{
    layout::{Constraint::*, Layout, Rect},
    style::{
        Color::{self, Rgb},
        Style, Stylize,
    },
    widgets::{Block, Clear, Gauge, Paragraph},
    Frame,
};
use Page::*;

const BG: Color = Rgb(15, 16, 30);
const PANEL: Color = Rgb(25, 26, 46);
const STRIPE: Color = Rgb(32, 33, 56);
const TEXT: Color = Rgb(241, 239, 255);
const MUTED: Color = Rgb(166, 170, 202);
const MINT: Color = Rgb(102, 244, 202);
const PINK: Color = Rgb(255, 132, 180);
const LILAC: Color = Rgb(188, 166, 255);
const GOLD: Color = Rgb(255, 206, 119);
const ACCENTS: [Color; 4] = [MINT, LILAC, GOLD, PINK];

fn row(r: Rect, i: u16) -> Rect {
    Rect::new(r.x, r.y + i, r.width, 1)
}
fn paint(f: &mut Frame, r: Rect, s: impl Into<String>, fg: Color, bg: Color) {
    f.render_widget(Paragraph::new(s.into()).fg(fg).bg(bg), r)
}
fn heading(f: &mut Frame, r: Rect, s: impl Into<String>, c: Color) {
    f.render_widget(Paragraph::new(s.into()).bold().fg(c).bg(STRIPE), r)
}
fn time(s: u64) -> String {
    format!("{}:{:02}", s / 60, s % 60)
}
fn buttons(f: &mut Frame, a: &mut App, r: Rect, keys: &[(char, &str)]) {
    let parts = Layout::horizontal(vec![Fill(1); keys.len()]).split(r);
    for (&part, &(k, s)) in parts.iter().zip(keys) {
        f.render_widget(
            Paragraph::new(format!("{}{}", "\n".repeat((part.height / 2) as usize), s))
                .bold()
                .centered()
                .fg(if k == ' ' { MINT } else { TEXT })
                .bg(STRIPE),
            part,
        );
        a.hits.push((part, Action::Key(K::Char(k))));
    }
}
pub fn draw(f: &mut Frame, a: &mut App) {
    let area = f.area();
    a.hits.clear();
    a.covers.begin_frame();
    f.render_widget(Block::new().bg(BG), area);
    if area.width < 36 || area.height < 14 {
        paint(f, area, "OpenTunes • resize to 36 × 14", MINT, BG);
        return;
    }
    scenery(f, a, [area, Rect::default()]);
    palette(f, a.c.theme);
    let backdrop = f.buffer_mut().clone();
    f.buffer_mut().reset();
    let wide = area.width >= 78;
    let rail = matches!(a.c.theme, 2 | 4 | 7) && area.width >= 98 && area.height >= 20;
    let [nav, body, now, progress, controls, status] = Layout::vertical([
        Length(if rail {
            0
        } else if area.height >= 21 {
            3
        } else {
            1
        }),
        Min(4),
        Length(1),
        Length(1),
        Length(if area.height >= 29 { 3 } else { 1 }),
        Length(1),
    ])
    .areas(area);
    let (nav, body) = if rail {
        let [nav, body] = Layout::horizontal([Length(15), Fill(1)]).areas(body);
        (nav, body)
    } else {
        (nav, body)
    };
    let [logo, tabs] = if rail {
        Layout::vertical([Length(3), Fill(1)]).areas(nav)
    } else {
        Layout::horizontal([Length(if wide { 15 } else { 0 }), Fill(1)]).areas(nav)
    };
    heading(
        f,
        logo,
        if nav.height == 3 {
            "\n ♫ OpenTunes"
        } else {
            " ♫ OpenTunes"
        },
        MINT,
    );
    let parts = if rail {
        Layout::vertical([Fill(1); PAGES.len()])
    } else {
        Layout::horizontal([Fill(1); PAGES.len()])
    }
    .split(tabs);
    for (i, &page) in PAGES.iter().enumerate() {
        let label = if wide {
            format!("{} {page:?}", i + 1)
        } else {
            ["Home", "Search", "Library", "Prefs"][i].into()
        };
        let label = if parts[i].height > 1 {
            format!("{}{label}", "\n".repeat((parts[i].height / 2) as usize))
        } else {
            label
        };
        let style = if a.page == page {
            Style::default().fg(BG).bg(ACCENTS[i]).bold()
        } else {
            Style::default().fg(TEXT).bg(PANEL)
        };
        f.render_widget(
            Paragraph::new(label).style(style).bold().centered(),
            parts[i],
        );
        a.hits
            .push((parts[i], Action::Key(K::Char((b'1' + i as u8) as char))))
    }
    let body = if !a.active.is_empty() || !a.pending.is_empty() || !a.failed.is_empty() || a.hold {
        let [rest, queue] = Layout::vertical([Fill(1), Length(1)]).areas(body);
        let [job, actions] = Layout::horizontal([Fill(1), Length(20)]).areas(queue);
        let msg = if a.retry_ready() {
            format!(" {} incomplete · z Retry", a.failed.len())
        } else if let Some((song, phase)) = a.active.get(a.frame / 40 % a.active.len().max(1)) {
            format!(
                " ↓ {} + {}  {phase} · {}",
                a.active.len(),
                a.pending.len(),
                song.title
            )
        } else {
            format!(
                " {} {}  {}",
                a.pending.len(),
                if a.hold { "held" } else { "waiting" },
                if a.hold { "· q Save & quit" } else { "" }
            )
        };
        paint(f, job, msg, GOLD, BG);
        buttons(
            f,
            a,
            actions,
            &[
                (
                    'z',
                    if a.retry_ready() {
                        "z Retry"
                    } else if a.hold {
                        "z Resume"
                    } else {
                        "z Hold"
                    },
                ),
                ('x', "x Clear"),
            ],
        );
        rest
    } else {
        body
    };
    let [left, right] = if wide && matches!(a.c.theme, 1 | 3 | 6) {
        let [deck, list] =
            Layout::horizontal([Length((body.width / 3).clamp(24, 38)), Fill(1)]).areas(body);
        [list, deck]
    } else if wide {
        Layout::horizontal([Fill(1), Length((body.width / 3).clamp(24, 38))]).areas(body)
    } else {
        Layout::vertical([
            Fill(1),
            Length(if body.height >= 19 {
                9
            } else if body.height >= 12 {
                6
            } else {
                2
            }),
        ])
        .areas(body)
    };
    if let Some(song) = a.focus().cloned() {
        a.covers.get(&song);
    }
    list(f, a, left);
    deck(f, a, right);
    let p = &a.player;
    let mode = if p.error.is_some() {
        "Retry"
    } else if p.loading && !p.paused {
        "Loading"
    } else if p.song.is_none() {
        "Ready"
    } else if p.paused {
        "Paused"
    } else {
        "Playing"
    };
    let name = p
        .song
        .as_ref()
        .map(|s| format!("{}  ·  {}", s.title, s.artist))
        .unwrap_or_else(|| "Enter to play".into());
    f.render_widget(ratatui::widgets::Clear, now);
    let [title, vol] = Layout::horizontal([Fill(1), Length(if wide { 32 } else { 9 })]).areas(now);
    let [state, track] = Layout::horizontal([Length(11), Fill(1)]).areas(title);
    heading(
        f,
        state,
        format!(" {mode:<9} "),
        if p.error.is_some() { PINK } else { MINT },
    );
    heading(f, track, name, TEXT);
    let downloads = a.active.len() + a.pending.len();
    let info = if wide {
        format!(" ↓ {downloads}  •  {}   ", a.c.format_label())
    } else {
        String::new()
    };
    paint(f, vol, format!("{info}Vol {}%", a.c.volume), GOLD, STRIPE);
    let duration = p.duration();
    let ratio = if duration > 0 {
        (p.position / duration as f64).min(1.)
    } else {
        0.
    };
    let end = if duration > 0 {
        time(duration)
    } else {
        "--:--".into()
    };
    f.render_widget(
        Gauge::default()
            .ratio(ratio)
            .gauge_style(Style::default().fg(LILAC).bg(PANEL))
            .label(format!("{} / {end}", time(p.position as u64))),
        progress,
    );
    a.hits.push((progress, Action::Seek));
    let keys = if wide {
        [
            ('p', "p ◀◀"),
            ('<', "← 10s"),
            (' ', "Space ▶Ⅱ"),
            ('>', "10s →"),
            ('n', "▶▶ n"),
            ('-', "− Vol"),
            ('+', "+ Vol"),
            ('d', "d Save"),
            ('/', "/ Find"),
            ('?', "Keys ?"),
            ('q', "Quit q"),
        ]
    } else {
        [
            ('p', "◀◀"),
            ('<', "-10"),
            (' ', "▶Ⅱ"),
            ('>', "+10"),
            ('n', "▶▶"),
            ('-', "−"),
            ('+', "+"),
            ('d', "↓"),
            ('/', "/"),
            ('?', "?"),
            ('q', "q"),
        ]
    };
    buttons(f, a, controls, &keys);
    let msg = if let Some(error) = a.player.error.as_ref().filter(|_| !a.editing) {
        format!(" Space to retry • {error}")
    } else if a.editing && a.page == Search {
        if let Some(error) = &a.search_error {
            format!(" {error}  •  Enter to retry")
        } else if a.searching {
            " Searching…   Enter Play   Esc Cancel".into()
        } else {
            " Type a song or artist   Enter Play   ↓ Browse".into()
        }
    } else if a.editing {
        " Enter submit   Esc cancel   Ctrl+U clear".into()
    } else {
        format!(" {}", a.status)
    };
    paint(f, status, msg, MUTED, BG);
    if a.show_help {
        let h = area.height.min(15);
        let w = area.width.min(62);
        let r = Rect::new((area.width - w) / 2, (area.height - h) / 2, w, h);
        f.render_widget(Clear, r);
        f.render_widget(Paragraph::new(" 1–4 / Tab   Switch page\n /           Search or paste link\n ↑ ↓ / j k   Select • wheel scroll\n Enter       Play / change setting\n Space       Pause / resume\n ← →         Seek 10s • click bar\n p n         Previous / next\n − +         Volume\n d / D       Save song/list\n z / x       Hold or clear waiting\n [ ]         Home playlists • r refresh\n Esc         Cancel / show history\n q           Quit").block(Block::bordered().title(" ♫ Controls • any key to close ").fg(MINT)).bg(PANEL).fg(TEXT),r);
    }
    let mut protected = vec![false; backdrop.content.len()];
    let width = area.width as usize;
    // Keep the text and a one-cell margin around it clear, including the
    // continuation cells of wide glyphs and native graphics placements.
    for (i, c) in f.buffer_mut().content.iter().enumerate() {
        if c.symbol() != " " || !matches!(c.bg, BG | PANEL | STRIPE) {
            protected[i] = true;
            if i % width > 0 {
                protected[i - 1] = true;
            }
            if i % width + 1 < width {
                protected[i + 1] = true;
            }
        }
    }
    for rect in a.covers.placements() {
        for y in rect.y..rect.bottom() {
            for x in rect.x..rect.right() {
                protected[backdrop.index_of(x, y)] = true;
            }
        }
    }
    palette(f, a.c.theme);
    for ((cell, sky), keep) in f
        .buffer_mut()
        .content
        .iter_mut()
        .zip(&backdrop.content)
        .zip(protected)
    {
        if keep {
            continue;
        }
        cell.bg = tint(cell.bg, sky.bg, 55);
        if sky.symbol() != " " {
            cell.set_symbol(sky.symbol());
            cell.fg = tint(cell.bg, sky.fg, 58);
        }
    }
}
fn tint(panel: Color, scene: Color, percent: u16) -> Color {
    let (Rgb(r, g, b), Rgb(x, y, z)) = (panel, scene) else {
        return panel;
    };
    let mix =
        |a: u8, b: u8| ((u16::from(a) * (100 - percent) + u16::from(b) * percent) / 100) as u8;
    Rgb(mix(r, x), mix(g, y), mix(b, z))
}
fn list(f: &mut Frame, a: &mut App, area: Rect) {
    f.render_widget(Block::new().bg(PANEL), area);
    let accent = ACCENTS[a.page as usize];

    let loading = a.searching && a.page == Search;
    let label = match a.page {
        Home => "Home  /  Downloaded playlists".to_string(),
        Search if a.query.is_empty() => "Search  /  Recent songs".into(),
        Search => "Search  /  Results".into(),
        Library if a.library_root => "Library  /  Playlists".into(),
        Library => format!(
            "‹ Library  /  {}",
            a.selected_playlist()
                .map_or("All downloaded songs", |p| p.name.as_str())
        ),
        Settings => "Settings  /  Enter to change".into(),
    };
    let indicator = if loading {
        ["◐", "◓", "◑", "◒"][a.frame / 3 % 4].into()
    } else if a.items.is_empty() {
        "".into()
    } else {
        format!("{:02}/{:02}", a.index + 1, a.items.len())
    };
    let [head, mut body] = Layout::vertical([Length(1), Fill(1)]).areas(area);
    let [label_area, count] = Layout::horizontal([Fill(1), Length(7)]).areas(head);
    heading(f, label_area, format!(" {label}"), accent);
    heading(f, count, indicator, accent);
    if a.page == Library && !a.library_root {
        a.hits.push((head, Action::Key(K::Esc)));
    }
    if a.page == Home && body.height >= 3 {
        let height = if body.height >= 7 { 3 } else { 1 };
        let [cards, title, rest] =
            Layout::vertical([Length(height), Length(1), Fill(1)]).areas(body);
        let count = (cards.width as usize / 20)
            .clamp(1, 4)
            .min(a.playlists.len().max(1));
        let [prev, center, next] = Layout::horizontal([Length(3), Fill(1), Length(3)]).areas(cards);
        for (r, ch, symbol) in [(prev, '[', " ‹ "), (next, ']', " › ")] {
            f.render_widget(
                Paragraph::new(format!("{}{symbol}", if height == 3 { "\n" } else { "" }))
                    .fg(GOLD)
                    .bg(STRIPE),
                r,
            );
            a.hits.push((r, Action::Key(K::Char(ch))));
        }
        if a.playlists.is_empty() {
            paint(f, row(center, height / 2), " Save a list with D", MUTED, BG);
        } else {
            let start = a
                .collection
                .saturating_sub(count)
                .min(a.playlists.len() - count);
            let parts = Layout::horizontal(vec![Fill(1); count]).split(center);
            for (j, &r) in parts.iter().enumerate() {
                let list = &a.playlists[start + j];
                let active = a.collection == start + j + 1;
                let bg = if active { MINT } else { BG };
                f.render_widget(Block::new().bg(bg), r);
                let [art, info] = Layout::horizontal([Length(height * 2), Fill(1)]).areas(r);
                tile(f, art, &list.tracks[0], &mut a.covers);
                paint(
                    f,
                    row(info, 0),
                    format!(" {}", list.name),
                    if active { BG } else { TEXT },
                    bg,
                );
                if height == 3 {
                    paint(
                        f,
                        row(info, 1),
                        format!(" {} tracks", list.tracks.len()),
                        if active { PANEL } else { LILAC },
                        bg,
                    );
                }
                a.hits.push((r, Action::Playlist(start + j + 1)));
            }
        }
        let label = match a.selected_playlist() {
            Some(list) => format!(" ‹ Recently played   /   {}", list.name),
            None => " Recently played".into(),
        };
        heading(f, title, label, GOLD);
        a.hits.push((title, Action::Playlist(0)));
        body = rest;
    }
    if a.page == Search && !a.items.is_empty() && body.height >= 7 && !a.editing {
        let [tools, rest] = Layout::vertical([Length(1), Fill(1)]).areas(body);
        buttons(
            f,
            a,
            tools,
            &[('r', "r Refresh"), ('d', "d Save"), ('D', "D Save all")],
        );
        body = rest;
    }
    if a.page == Search || a.editing {
        let [field, rest] = Layout::vertical([Length(1), Fill(1)]).areas(body);
        let [field, submit] =
            Layout::horizontal([Fill(1), Length(if a.editing { 7 } else { 0 })]).areas(field);
        if a.editing {
            paint(
                f,
                submit,
                if a.page == Search {
                    " ▶ Play"
                } else {
                    " Enter "
                },
                BG,
                MINT,
            );
            a.hits.push((submit, Action::Submit));
        }
        let text = if a.page == Search && a.editing && a.query.is_empty() {
            " › ▏ Type a song, artist or link".into()
        } else if a.editing {
            format!(
                " › {}▏",
                a.query
                    .chars()
                    .rev()
                    .take(field.width.saturating_sub(5) as usize)
                    .collect::<Vec<_>>()
                    .into_iter()
                    .rev()
                    .collect::<String>()
            )
        } else if a.query.is_empty() {
            " /  Find a song or paste a link".into()
        } else {
            format!(" /  {}", a.query)
        };
        paint(f, field, text, TEXT, BG);
        if !a.editing {
            a.hits.push((field, Action::Edit));
        }
        body = rest;
        if a.page == Search && a.query.is_empty() && !a.c.queries.is_empty() {
            let [queries, rest] = Layout::vertical([Length(1), Fill(1)]).areas(body);
            let parts = Layout::horizontal(vec![Fill(1); a.c.queries.len().min(3)]).split(queries);
            for (i, r) in parts.iter().enumerate() {
                paint(f, *r, format!(" ↻ {}", a.c.queries[i]), GOLD, STRIPE);
                a.hits.push((*r, Action::Query(i)))
            }
            body = rest
        }
    }
    if a.page == Settings {
        let c = &a.c;
        let on = |x| {
            if x {
                "On".to_string()
            } else {
                "Off".to_string()
            }
        };
        let mut settings = vec![
            ("File format", c.format.to_uppercase()),
            ("Bitrate", format!("{} kbps", c.rate)),
            ("Lyrics", on(c.lyrics)),
            ("LRC sidecar", on(c.lrc)),
            ("Downloads", format!("{} workers", c.workers)),
            ("Autoplay", on(c.autoplay)),
            ("Music folder", c.dir.display().to_string()),
            ("Interface", crate::media::THEMES[c.theme].into()),
            ("Clear history", "Enter".into()),
        ];
        if c.format != "mp3" {
            settings.remove(1);
        }
        let size = settings.len() as u16;
        let lines = if body.height >= size * 2 { 2 } else { 1 };
        let offset = (a.index + 1).saturating_sub((body.height / lines) as usize);
        for (i, (key, value)) in settings.iter().enumerate().skip(offset) {
            let y = (i - offset) as u16 * lines;
            if y >= body.height {
                break;
            }
            let (fg, bg) = if i == a.index {
                (BG, accent)
            } else {
                (TEXT, if i.is_multiple_of(2) { PANEL } else { STRIPE })
            };
            let r = Rect::new(body.x, body.y + y, body.width, lines);
            if lines == 2 {
                paint(f, row(r, 0), format!(" {key}"), fg, bg);
                paint(f, row(r, 1), format!("   {value}"), fg, bg)
            } else {
                paint(f, r, format!(" {key}  ›  {value}"), fg, bg)
            }
            a.hits.push((r, Action::Row(i)))
        }
        return;
    }
    if a.items.is_empty() {
        let [hint, actions, _] = Layout::vertical([Length(1), Length(1), Fill(1)]).areas(body);
        let text = if loading {
            " Tuning in…"
        } else {
            match a.page {
                Library => " No audio yet · d saves a song",
                Search if a.search_error.is_some() => " No matches • try another name",
                Search => " Search to start your history",
                _ => " Play a song to start your history",
            }
        };
        paint(f, hint, text, TEXT, PANEL);
        buttons(
            f,
            a,
            actions,
            &[('/', "/ Search"), ('3', "Library"), ('r', "Refresh")],
        );
        return;
    }
    let step = match body.height {
        0..=8 => 2,
        9..=18 => 3,
        19..=32 => 4,
        _ => 5,
    };
    let visible = (body.height / step).max(1) as usize;
    let start = a
        .index
        .saturating_sub(visible / 2)
        .min(a.items.len().saturating_sub(visible));
    let count = visible.min(a.items.len());
    let used = (body.height as usize).min(count * 6);
    let art_height = (used / count).min(5) as u16;
    for j in 0..count {
        let i = start + j;
        let s = &a.items[i];
        let y = (used * j / count) as u16;
        let height = (used * (j + 1) / count) as u16 - y;
        let r = Rect::new(body.x, body.y + y, body.width, height);
        let (fg, dim, bg) = if i == a.index {
            (BG, BG, accent)
        } else {
            (
                TEXT,
                MUTED,
                if i.is_multiple_of(2) { PANEL } else { STRIPE },
            )
        };
        f.render_widget(Block::new().bg(bg), r);
        let art_size = art_height;
        let cover = Rect::new(
            r.x + 1,
            r.y + (height - art_size) / 2,
            art_size * 2,
            art_size,
        );
        tile(f, cover, s, &mut a.covers);
        let x = cover.right() + 2;
        let width = r.right() - x - 7;
        let top = r.y + (height.saturating_sub(2)) / 2;
        let title = Rect::new(x, top, width, 1);
        let artist = Rect::new(x, top + 1, width, 1);
        f.render_widget(Paragraph::new(s.title.as_str()).fg(fg).bg(bg).bold(), title);
        if height > 1 {
            let details = if !s.album.is_empty() && width > 36 {
                format!("{}  ·  {}", s.artist, s.album)
            } else {
                s.artist.clone()
            };
            paint(f, artist, details, dim, bg);
        }
        let number = if a.library_root {
            "Open ›".into()
        } else if a
            .player
            .song
            .as_ref()
            .is_some_and(|playing| playing.same_track(s))
        {
            "▶".into()
        } else if s.seconds == 0 {
            format!("#{:02}", i + 1)
        } else {
            time(s.seconds)
        };
        paint(f, Rect::new(r.right() - 6, top, 6, 1), number, dim, bg);
        a.hits.push((r, Action::Row(i)));
    }
}

fn tile(f: &mut Frame, r: Rect, s: &Song, covers: &mut crate::covers::Covers) {
    if covers.place(s, r) {
        f.render_widget(Block::new().bg(BG), r);
        return;
    }
    let image = covers.get(s);
    let seed = s
        .artist
        .bytes()
        .chain(s.title.bytes())
        .fold(0usize, |v, b| v.wrapping_mul(31).wrapping_add(b as usize));
    let color = ACCENTS[seed % ACCENTS.len()];
    for y in 0..r.height {
        for x in 0..r.width {
            let pixel = |dy: u16| {
                if let Some(img) = image {
                    let w = img.width();
                    let h = img.height();
                    let mut total = [0u32; 3];
                    let (x0, x1) = (
                        x as u32 * w / r.width as u32,
                        (x as u32 + 1) * w / r.width as u32,
                    );
                    let y = (2 * y + dy) as u32;
                    let (y0, y1) = (
                        y * h / (2 * r.height as u32),
                        (y + 1) * h / (2 * r.height as u32),
                    );
                    for sy in y0..y1 {
                        for sx in x0..x1 {
                            let pixel = img.get_pixel(sx, sy);
                            for c in 0..3 {
                                total[c] += pixel[c] as u32;
                            }
                        }
                    }
                    let [red, green, blue] = total.map(|v| (v / ((x1 - x0) * (y1 - y0))) as u8);
                    Rgb(red, green, blue)
                } else if (x + 2 * y + dy + ((seed % 7) as u16)) % 6 < 2 {
                    color
                } else {
                    STRIPE
                }
            };
            f.buffer_mut()[(r.x + x, r.y + y)]
                .set_char('▀')
                .set_fg(pixel(0))
                .set_bg(pixel(1));
        }
    }
    if image.is_none() {
        f.buffer_mut()[(r.x + r.width / 2, r.y + r.height / 2)]
            .set_char('♫')
            .set_fg(TEXT)
            .set_bg(BG);
    }
}

fn visualizer(f: &mut Frame, a: &App, r: Rect) {
    if r.height == 0 {
        return;
    }
    let levels = &a.player.levels;
    let blocks = [' ', '▁', '▂', '▃', '▄', '▅', '▆', '▇', '█'];
    for x in 1..r.width - 1 {
        let index = (x - 1) as usize * levels.len() / (r.width - 2) as usize;
        let power = if a.player.loading || a.player.song.is_none() {
            0.
        } else {
            levels[index]
        };
        let units = (power * (r.height * 8) as f32).round() as u16;
        let hue = (x - 1) as f32 / (r.width - 2) as f32 * std::f32::consts::TAU;
        let base = if matches!(a.c.theme, 5 | 7) {
            93.
        } else {
            170.
        };
        let channel = |offset: f32| (base + 78. * (hue + offset).cos()).round() as u8;
        let color = Rgb(channel(2.1), channel(0.), channel(-2.1));
        for y in 0..r.height {
            let n = units.saturating_sub(y * 8).min(8);
            let (glyph, fg) = if y == 0 && n == 0 {
                ('·', MUTED)
            } else {
                (blocks[n as usize], color)
            };
            f.buffer_mut()[(r.x + x, r.bottom() - 1 - y)]
                .set_char(glyph)
                .set_fg(fg)
                .set_bg(BG);
        }
    }
}
fn deck(f: &mut Frame, a: &mut App, area: Rect) {
    f.render_widget(Block::new().bg(BG), area);
    let viz_height = if a.player.song.is_none() {
        0
    } else if area.height >= 12 {
        area.height * 2 / 5
    } else if area.height >= 8 {
        2
    } else if area.height >= 6 {
        1
    } else {
        0
    };
    let [mut queue, viz] = Layout::vertical([Fill(1), Length(viz_height)]).areas(area);
    visualizer(f, a, viz);
    if let Some(line) = a.player.lyric() {
        if queue.height > 3 {
            queue.height -= 1;
            paint(
                f,
                row(area, queue.height),
                format!(" ♪ {line}"),
                GOLD,
                PANEL,
            )
        }
    }
    if queue.height > 0 {
        let playing = a.player.song.is_some();
        let (tracks, first) = if playing {
            (&a.queue, a.current + 1)
        } else {
            (
                &a.items,
                if a.library_root {
                    a.items.len()
                } else {
                    a.index + 1
                },
            )
        };
        let mut top = 0;
        if queue.height >= 6 {
            if let Some(s) = a.focus().cloned() {
                let h = if queue.height >= 12 { 4 } else { 3 };
                let r = Rect::new(queue.x, queue.y, queue.width, h);
                f.render_widget(Block::new().bg(PANEL), r);
                tile(f, Rect::new(r.x, r.y, h * 2, h), &s, &mut a.covers);
                let details = Rect::new(r.x + 2 * h + 1, r.y, r.width - 2 * h - 1, h);
                paint(
                    f,
                    row(details, 0),
                    if playing {
                        "● NOW PLAYING"
                    } else {
                        "◆ SELECTED"
                    },
                    PINK,
                    PANEL,
                );
                f.render_widget(
                    Paragraph::new(s.title).fg(TEXT).bg(PANEL).bold(),
                    row(details, 1),
                );
                paint(f, row(details, 2), s.artist, LILAC, PANEL);
                if h == 4 {
                    paint(f, row(details, 3), s.album, MUTED, PANEL)
                }
                top += h;
            }
        }
        if top == 0 && queue.height >= 2 {
            if let Some(track) = a.focus() {
                paint(f, row(queue, 0), format!(" ♫ {}", track.title), PINK, PANEL);
                top = 1;
            }
        }
        if top > 0 && !playing {
            a.hits.push((
                Rect::new(queue.x, queue.y, queue.width, top),
                Action::Row(a.index),
            ));
        }
        heading(
            f,
            row(queue, top),
            format!("  Up Next   ·   {}", tracks.len().saturating_sub(first)),
            GOLD,
        );
        top += 1;
        let n = (queue.height - top) / 2;
        for (j, s) in tracks.iter().skip(first).take(n as usize).enumerate() {
            let r = Rect::new(queue.x, queue.y + top + 2 * j as u16, queue.width, 2);
            let bg = if j.is_multiple_of(2) { BG } else { PANEL };
            tile(f, Rect::new(r.x, r.y, 4, 2), s, &mut a.covers);
            let text = Rect::new(r.x + 5, r.y, r.width - 5, 2);
            paint(f, row(text, 0), &s.title, TEXT, bg);
            paint(f, row(text, 1), &s.artist, MUTED, bg);
            a.hits.push((
                r,
                if playing {
                    Action::Queued(first + j)
                } else {
                    Action::Row(first + j)
                },
            ));
        }
        if first >= tracks.len() && queue.height > top {
            let text = if playing {
                "  End of queue"
            } else if a.page == Search {
                "  Find a song or artist"
            } else {
                "  Select a track to play"
            };
            paint(f, row(queue, top), text, MUTED, BG);
        }
    }
}
// Apply the palette after layout so all controls, including the player, share
// the theme. Never recolor the album pictures.
fn palette(f: &mut Frame, theme: usize) {
    let colors = match theme {
        1 => [
            Rgb(28, 15, 21),
            Rgb(46, 24, 32),
            Rgb(64, 32, 41),
            Rgb(255, 240, 213),
            Rgb(208, 164, 152),
            Rgb(255, 172, 88),
            Rgb(255, 106, 106),
            Rgb(250, 151, 193),
            Rgb(244, 213, 98),
        ],
        2 => [
            Rgb(5, 23, 34),
            Rgb(8, 38, 53),
            Rgb(12, 56, 72),
            Rgb(229, 255, 252),
            Rgb(143, 196, 207),
            Rgb(87, 222, 237),
            Rgb(137, 176, 255),
            Rgb(90, 234, 178),
            Rgb(222, 244, 138),
        ],
        3 => [
            Rgb(34, 22, 35),
            Rgb(54, 32, 50),
            Rgb(73, 40, 61),
            Rgb(255, 240, 244),
            Rgb(212, 170, 189),
            Rgb(255, 161, 188),
            Rgb(255, 195, 222),
            Rgb(198, 179, 255),
            Rgb(163, 234, 189),
        ],
        4 => [
            Rgb(7, 18, 12),
            Rgb(14, 33, 22),
            Rgb(21, 54, 35),
            Rgb(226, 255, 232),
            Rgb(153, 201, 163),
            Rgb(130, 250, 150),
            Rgb(107, 226, 187),
            Rgb(203, 249, 140),
            Rgb(255, 218, 118),
        ],
        5 => [
            Rgb(255, 246, 234),
            Rgb(255, 237, 219),
            Rgb(242, 221, 205),
            Rgb(48, 34, 54),
            Rgb(116, 84, 106),
            Rgb(0, 115, 99),
            Rgb(165, 43, 85),
            Rgb(84, 68, 162),
            Rgb(150, 64, 15),
        ],
        6 => [
            Rgb(10, 6, 25),
            Rgb(28, 16, 54),
            Rgb(49, 27, 80),
            Rgb(253, 242, 255),
            Rgb(193, 164, 213),
            Rgb(67, 247, 255),
            Rgb(255, 101, 220),
            Rgb(181, 144, 255),
            Rgb(255, 210, 104),
        ],
        7 => [
            Rgb(234, 246, 255),
            Rgb(220, 239, 252),
            Rgb(194, 223, 243),
            Rgb(9, 35, 67),
            Rgb(55, 95, 128),
            Rgb(2, 84, 120),
            Rgb(167, 40, 88),
            Rgb(68, 66, 152),
            Rgb(147, 65, 17),
        ],
        _ => return,
    };
    let remap = |c| match c {
        BG => colors[0],
        PANEL => colors[1],
        STRIPE => colors[2],
        TEXT => colors[3],
        MUTED => colors[4],
        MINT => colors[5],
        PINK => colors[6],
        LILAC => colors[7],
        GOLD => colors[8],
        _ => c,
    };
    for cell in &mut f.buffer_mut().content {
        if cell.symbol() != "▀" {
            cell.fg = remap(cell.fg);
            cell.bg = remap(cell.bg);
        }
    }
}
// Lay out one scene in terminal coordinates. The two panels expose
// different parts of it, even when the player moves to the left.
fn scenery(f: &mut Frame, a: &App, panels: [Rect; 2]) {
    let [main, side] = panels;
    let r = match (main.is_empty(), side.is_empty()) {
        (true, true) => return,
        (false, true) => main,
        (true, false) => side,
        _ => main.union(side),
    };
    for panel in panels {
        if !panel.is_empty() {
            f.render_widget(Block::new().bg(BG), panel);
        }
    }
    let seed = a.seed ^ a.c.theme as u64;
    let noise = |i: u64| {
        let mut v = seed.wrapping_add(i.wrapping_mul(0x9e3779b97f4a7c15));
        v = (v ^ (v >> 30)).wrapping_mul(0xbf58476d1ce4e5b9);
        v = (v ^ (v >> 27)).wrapping_mul(0x94d049bb133111eb);
        (v ^ (v >> 31)) as u32
    };
    let w = r.width as u32;
    let h = r.height as u32;
    let tick = (a.frame / 2) as u32;
    let mut dot = |x: u32, y: u32, ch: char, fg: Color, bg: Color| {
        if x < w && y < h {
            let cell = (r.x + x as u16, r.y + y as u16);
            if panels.iter().any(|panel| panel.contains(cell.into())) {
                f.buffer_mut()[cell].set_char(ch).set_fg(fg).set_bg(bg);
            }
        }
    };
    let stage = Stage { w, h, tick };
    match a.c.theme {
        1 => skyline_train(stage, main, side, r, &noise, &mut dot),
        2 => lagoon_scene(stage, main, side, r, &noise, &mut dot),
        3 => sakura_scene(stage, &noise, &mut dot),
        4 => phosphor_scene(stage, main, side, r, &noise, &mut dot),
        5 => daybreak_scene(stage, main, side, r, &noise, &mut dot),
        6 => ultraviolet_scene(stage, main, side, r, &noise, &mut dot),
        7 => glacier_scene(stage, main, side, r, &noise, &mut dot),
        _ => space_scene(stage, main, side, r, &noise, &mut dot),
    }
}

#[derive(Clone, Copy)]
struct Stage {
    w: u32,
    h: u32,
    tick: u32,
}

const BRAILLE: [[u8; 4]; 2] = [[1, 2, 4, 64], [8, 16, 32, 128]];

fn hero_sky(main: Rect, side: Rect, r: Rect) -> Rect {
    let shared_top = main.y.max(side.y);
    let shared_height = main.bottom().min(side.bottom()).saturating_sub(shared_top);
    if shared_height >= 7 && shared_height * 2 >= r.height {
        Rect::new(r.x, shared_top, r.width, shared_height)
    } else if main.area() >= side.area() {
        main
    } else {
        side
    }
}

struct Canvas {
    w: u32,
    h: u32,
    bits: Vec<u8>,
    fg: Vec<Color>,
    prio: Vec<u8>,
}

impl Canvas {
    fn new(w: u32, h: u32) -> Self {
        let len = (w as usize) * (h as usize);
        Self {
            w,
            h,
            bits: vec![0; len],
            fg: vec![MUTED; len],
            prio: vec![0; len],
        }
    }

    fn px(&mut self, sx: i32, sy: i32, c: Color, p: u8) {
        if sx < 0 || sy < 0 {
            return;
        }
        let ux = sx as u32;
        let uy = sy as u32;
        if ux >= self.w * 2 || uy >= self.h * 4 {
            return;
        }
        let idx = (uy / 4 * self.w + ux / 2) as usize;
        self.bits[idx] |= BRAILLE[(ux & 1) as usize][(uy & 3) as usize];
        if p >= self.prio[idx] {
            self.fg[idx] = c;
            self.prio[idx] = p;
        }
    }

    fn pxf(&mut self, sx: f32, sy: f32, c: Color, p: u8) {
        if sx.is_finite() && sy.is_finite() {
            self.px(sx.round() as i32, sy.round() as i32, c, p);
        }
    }

    fn line(&mut self, x0: f32, y0: f32, x1: f32, y1: f32, c: Color, p: u8) {
        let steps = (x1 - x0).abs().max((y1 - y0).abs()).ceil().max(1.) as u32;
        let n = steps.min(self.w * 2 + self.h * 4 + 16);
        for i in 0..=n {
            let t = i as f32 / n as f32;
            self.pxf(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, c, p);
        }
    }

    fn flush_over(
        &self,
        bg_at: impl Fn(u32, u32) -> Color,
        dot: &mut impl FnMut(u32, u32, char, Color, Color),
    ) {
        for y in 0..self.h {
            for x in 0..self.w {
                let idx = (y * self.w + x) as usize;
                let bits = self.bits[idx];
                if bits != 0 {
                    if let Some(ch) = char::from_u32(0x2800 + u32::from(bits)) {
                        dot(x, y, ch, self.fg[idx], bg_at(x, y));
                    }
                }
            }
        }
    }
}

fn bayer2(x: i32, y: i32) -> f32 {
    match ((x & 1) << 1) | (y & 1) {
        0 => 0.15,
        3 => 0.40,
        2 => 0.65,
        _ => 0.90,
    }
}

fn rgb_mix(a: (u8, u8, u8), b: (u8, u8, u8), t: f32) -> Color {
    let k = t.clamp(0., 1.);
    let ch = |u: u8, v: u8| (f32::from(u) + (f32::from(v) - f32::from(u)) * k).round() as u8;
    Rgb(ch(a.0, b.0), ch(a.1, b.1), ch(a.2, b.2))
}

fn rgb_mix_t(a: (u8, u8, u8), b: (u8, u8, u8), t: f32) -> (u8, u8, u8) {
    let k = t.clamp(0., 1.);
    let ch = |u: u8, v: u8| (f32::from(u) + (f32::from(v) - f32::from(u)) * k).round() as u8;
    (ch(a.0, b.0), ch(a.1, b.1), ch(a.2, b.2))
}

fn rgb3(a: (u8, u8, u8), b: (u8, u8, u8), c: (u8, u8, u8), t: f32) -> (u8, u8, u8) {
    let k = t.clamp(0., 1.);
    if k < 0.5 {
        rgb_mix_t(a, b, k * 2.)
    } else {
        rgb_mix_t(b, c, (k - 0.5) * 2.)
    }
}

fn to_rgb(c: (u8, u8, u8)) -> Color {
    Rgb(c.0, c.1, c.2)
}

fn sample_ridge(x: f32, pts: &[(f32, f32)]) -> f32 {
    if pts.is_empty() {
        return 1.0;
    }
    if x <= pts[0].0 {
        return pts[0].1;
    }
    for win in pts.windows(2) {
        let (x0, y0) = win[0];
        let (x1, y1) = win[1];
        if x <= x1 {
            let span = (x1 - x0).max(1e-4);
            let t = ((x - x0) / span).clamp(0., 1.);
            return y0 + (y1 - y0) * t;
        }
    }
    pts[pts.len() - 1].1
}

fn skyline_train(
    Stage { w, h, tick }: Stage,
    main: Rect,
    side: Rect,
    r: Rect,
    noise: &dyn Fn(u64) -> u32,
    dot: &mut impl FnMut(u32, u32, char, Color, Color),
) {
    let mut track = h * 4 / 5;
    if main.y.max(side.y) + 1 < main.bottom().min(side.bottom()) {
        track = track.clamp(
            u32::from(main.y.max(side.y) + 1 - r.y),
            u32::from(main.bottom().min(side.bottom()) - 1 - r.y),
        );
    }
    // A moving elevated train passes between two layers of buildings.
    for x in 0..w {
        for (layer, width) in [(0, 7), (1, 5)] {
            let column = (x + layer * 2) / width;
            let height =
                (noise((column + layer * 419) as u64) % h.max(2)) * (3 - layer) / 5 + h / 6;
            for y in h.saturating_sub(height)..h {
                let light = noise((x + 1024 * y) as u64);
                let lit = (x + layer * 2) % width != 0 && (light % 30 + tick / 16) % 7 < 2;
                let color = if layer == 0 {
                    MUTED
                } else if light.is_multiple_of(2) {
                    MINT
                } else {
                    PINK
                };
                dot(
                    x,
                    y,
                    if lit { '▪' } else { ' ' },
                    color,
                    if layer == 0 { PANEL } else { STRIPE },
                );
            }
        }
        if h >= 5 {
            let y = track;
            let car = (x + w + 30 - tick % (w + 30)) % (w + 30);
            dot(x, y, '━', MUTED, PANEL);
            if car < 28 && car % 7 != 6 {
                dot(
                    x,
                    y - 1,
                    if car.is_multiple_of(7) { '▐' } else { '▪' },
                    BG,
                    LILAC,
                );
            }
        }
    }
    for i in 0..(w * h / 34 + 2).min(180) {
        let n = noise(901 + i as u64);
        let y = (n % h + tick / (1 + n % 4)) % h;
        if h < 5 || (y != track && y + 1 != track) {
            dot(((n >> 8) % w + y / 3) % w, y, '╱', STRIPE, BG);
        }
    }
}

fn space_scene(
    Stage { w, h, tick }: Stage,
    main: Rect,
    side: Rect,
    r: Rect,
    noise: &dyn Fn(u64) -> u32,
    dot: &mut impl FnMut(u32, u32, char, Color, Color),
) {
    // Slow drift and independent brightness cycles keep most cells still.
    for i in 0..(w * h / 37 + 3).min(260) {
        let n = noise(117 + i as u64);
        let x = (n % w + tick / (16 + n % 24)) % w;
        let y = (n >> 12) % h;
        let (ch, color) = match ((n >> 8) + tick / 4) % 19 {
            0 => ('✧', TEXT),
            1 | 18 => ('∙', LILAC),
            2..=9 => ('·', MUTED),
            _ => ('⠂', STRIPE),
        };
        dot(x, y, ch, color, BG);
    }
    let flight = (tick + noise(91) % 180) % 180;
    if flight < 24 {
        let x = w * (24 - flight) / 24;
        let y = h * flight / 42;
        for (j, (ch, fg)) in [('•', TEXT), ('⠉', LILAC), ('⠒', MUTED), ('⠤', STRIPE)]
            .into_iter()
            .enumerate()
        {
            dot(x + j as u32, y.saturating_sub(j as u32 / 2), ch, fg, BG);
        }
    }
    // Keep Saturn whole in the largest unobstructed portion of the sky.
    let shared_top = main.y.max(side.y);
    let shared_height = main.bottom().min(side.bottom()).saturating_sub(shared_top);
    let sky = if shared_height >= 7 && shared_height * 2 >= r.height {
        Rect::new(r.x, shared_top, r.width, shared_height)
    } else if main.area() >= side.area() {
        main
    } else {
        side
    };
    let radius = (sky.height as f32 * 0.24)
        .min(sky.width as f32 / 10.)
        .min(4.8);
    if radius < 1.2 {
        return;
    }
    let cx = (sky.x - r.x) as f32 + sky.width as f32 * 0.5;
    let cy = (sky.y - r.y) as f32 + sky.height as f32 * 0.5;
    let phase = (noise(20) % 628) as f32 / 100. + tick as f32 * 0.028;
    let moon = |paint: &mut dyn FnMut(u32, u32, char, Color, Color)| {
        let x = cx + 4.7 * radius * phase.cos();
        let y = cy + radius * (phase.sin() * 0.65 - phase.cos() * 0.75);
        paint(x as u32, y as u32, '●', MUTED, BG);
    };
    if phase.sin() < 0. {
        moon(dot);
    }
    saturn(cx, cy, radius, dot);
    if phase.sin() >= 0. {
        moon(dot);
    }
}

fn lagoon_scene(
    Stage { w, h, tick }: Stage,
    main: Rect,
    side: Rect,
    r: Rect,
    noise: &dyn Fn(u64) -> u32,
    dot: &mut impl FnMut(u32, u32, char, Color, Color),
) {
    if w < 4 || h < 4 {
        return;
    }
    let t = tick as f32 * 0.08;
    let sw = (w * 2) as f32;
    let sh = (h * 4) as f32;
    let wf = w as f32;
    let hf = h as f32;
    let surf_at = |sx: f32| {
        (hf * 0.13) * 4.
            + (sx * 0.082 + t * 0.85).sin() * 2.2
            + (sx * 0.038 - t * 0.50 + 1.1).sin() * 1.4
    };
    let bed_back = |x: f32| hf * 0.83 + (x * 0.068 + 0.8).sin() * 1.2 + (x * 0.029).cos() * 0.9;
    let bed_front = |x: f32| hf * 0.90 + (x * 0.088 + 2.5).sin() * 1.0 + (x * 0.041).sin() * 0.7;

    // Clean horizontal depth wash + cell-safe seabed fill (zero blocky sunbeams).
    let mut bgs = vec![BG; (w * h) as usize];
    let mid_y = (hf * 0.66).ceil() as u32;
    for y in 0..h {
        for x in 0..w {
            let xf = x as f32;
            let idx = (y * w + x) as usize;
            let bf = bed_front(xf).ceil() as u32;
            let bb = bed_back(xf).ceil() as u32;
            if y >= bf {
                bgs[idx] = STRIPE;
            } else if y >= bb || y >= mid_y {
                bgs[idx] = PANEL;
            }
            if bgs[idx] != BG {
                dot(x, y, ' ', MUTED, bgs[idx]);
            }
        }
    }
    let bg_at = |x: u32, y: u32| bgs[(y * w + x) as usize];
    let mut canvas = Canvas::new(w, h);

    // Silky diagonal Braille volumetric god-rays descending from the sunlit surface.
    let shafts = [
        (0.16, 10.0, 0.24),
        (0.41, 13.5, 0.27),
        (0.69, 11.0, 0.25),
        (0.87, 8.5, 0.22),
    ];
    for (i, &(anchor, half_w, tilt)) in shafts.iter().enumerate() {
        let sway = (t * 0.28 + i as f32 * 1.9).sin() * 5.0;
        let top_x = sw * anchor + sway;
        let top_y = surf_at(top_x.clamp(0., sw - 1.)) + 2.;
        let max_y = sh * 0.78;
        let y0 = top_y.max(0.) as i32;
        let y1 = max_y.min(sh - 1.) as i32;
        for sy in y0..=y1 {
            let p = ((sy as f32 - top_y) / (max_y - top_y).max(1.)).clamp(0., 1.);
            let center = top_x + (sy as f32 - top_y) * tilt;
            let hw = half_w * (0.55 + p * 1.15);
            let x0 = (center - hw).max(0.) as i32;
            let x1 = (center + hw).min(sw - 1.) as i32;
            for sx in x0..=x1 {
                let d = ((sx as f32 - center) / hw.max(1.)).abs();
                let density = (1. - d * d) * (1. - p) * 0.27;
                if density > 0.05 && bayer2(sx, sy) < density && (sx + sy).rem_euclid(2) == 0 {
                    canvas.px(sx, sy, if p < 0.22 { MINT } else { MUTED }, 0);
                }
            }
        }
    }

    // Lush shimmering ocean surface wave with bright crest glints and ripple echo.
    for sx in 0..(w * 2) {
        let sxf = sx as f32;
        let sy = surf_at(sxf);
        canvas.pxf(sxf, sy, MINT, 3);
        canvas.pxf(sxf, sy + 1.0, LILAC, 2);
        let glint = (sxf * 0.14 - t * 1.2).sin() * (sxf * 0.31 + t * 0.7).cos() > 0.54;
        if glint {
            canvas.pxf(sxf, sy - 0.8, TEXT, 5);
        }
        if (sx + tick / 2).is_multiple_of(3) {
            canvas.pxf(sxf, sy + 3.2 + (sxf * 0.19 - t).sin() * 0.9, MUTED, 1);
        }
    }

    // Smooth curved seabed contour seams (filling cleanly up to the cell-aligned bed fill).
    for sx in 0..(w * 2) {
        let xf = sx as f32 * 0.5;
        let by = bed_back(xf) * 4.;
        let fy = bed_front(xf) * 4.;
        canvas.pxf(sx as f32, by, MUTED, 1);
        let fy_end = (bed_front(xf).ceil() * 4.) as i32;
        for py in (fy.round() as i32)..fy_end {
            if py == fy.round() as i32 {
                canvas.px(sx as i32, py, MINT, 2);
            } else if bayer2(sx as i32, py) < 0.55 {
                canvas.px(sx as i32, py, MUTED, 1);
            }
        }
    }

    // Sinuous tapered underwater kelp fronds (clean organic S-curves, zero stick branches).
    let kelp_count = (w / 14).clamp(4, 8);
    for k in 0..kelp_count {
        let n = noise(340 + k as u64);
        let bx = ((k as f32 + 0.45) * wf / kelp_count as f32) + ((n % 5) as f32 - 2.0);
        let base_sy = bed_front(bx.clamp(0., wf - 1.)) * 4. + 1.5;
        let tall = (sh * (0.18 + (n % 14) as f32 * 0.011)).clamp(10., sh * 0.36);
        let fronds = if n.is_multiple_of(2) { 2 } else { 1 };
        for f_i in 0..fronds {
            let f_h = tall * if f_i == 0 { 1.0 } else { 0.68 };
            let lean = if f_i == 0 { 0.0 } else { 4.2 };
            let steps = f_h.ceil() as u32;
            for s in 0..=steps {
                let p = s as f32 / steps.max(1) as f32;
                let sway =
                    (t * 0.85 + p * 3.6 + k as f32 * 1.5 + f_i as f32).sin() * (1.0 + p * 3.8);
                let cx = bx * 2. + lean * p + sway;
                let sy = base_sy - p * f_h;
                let half_leaf = (1. - p) * 1.3 + (p * 11. + k as f32).sin().abs() * 1.1;
                let c = if p > 0.72 {
                    MINT
                } else if p > 0.32 {
                    LILAC
                } else {
                    MUTED
                };
                canvas.pxf(cx, sy, c, 2);
                if half_leaf > 0.85 {
                    canvas.pxf(cx - half_leaf, sy, c, 1);
                    canvas.pxf(cx + half_leaf, sy, c, 1);
                }
            }
        }
    }

    // Sparse delicate rising micro-bubbles from the seabed.
    for i in 0..(w * h / 110 + 6).min(30) {
        let n = noise(310 + i as u64);
        let bx = ((n % (w * 2)) as f32 + (t * 0.8 + i as f32 * 1.4).sin() * 2.4).rem_euclid(sw);
        let top = surf_at(bx) + 4.;
        let span = (sh * 0.88 - top).max(6.);
        let frac = (((n >> 8) as f32 * 0.017) + tick as f32 * (0.008 + (n % 4) as f32 * 0.002))
            .rem_euclid(1.);
        let by = sh * 0.88 - frac * span;
        if by > top {
            if n.is_multiple_of(5) {
                // Tiny crisp hollow bubble dot pair.
                canvas.pxf(bx, by, TEXT, 3);
                canvas.pxf(bx + 1.0, by - 1.0, MINT, 2);
            } else {
                canvas.pxf(bx, by, MINT, 2);
            }
        }
    }

    // Hero subject: sleek gliding Braille manta ray in 3/4 underwater silhouette.
    let sky = hero_sky(main, side, r);
    if sky.width >= 18 && sky.height >= 8 {
        let s_left = (sky.x - r.x) as f32 * 2.;
        let s_w = sky.width as f32 * 2.;
        let span = s_w + 96.;
        let mx =
            s_left - 44. + ((tick as f32 * 0.66 + s_w * 0.48 + (noise(391) % 30) as f32) % span);
        let my = ((sky.y - r.y) as f32 + sky.height as f32 * 0.44) * 4. + (t * 0.55).sin() * 4.2;
        let scale = (sky.width as f32 * 0.21).clamp(14., 25.);
        let flap = (t * 0.92).sin();

        // Long slender sinuous whip tail trailing behind.
        for s in 0..=44 {
            let p = s as f32 / 44.;
            let tx = mx - scale * 0.55 - p * scale * 1.25;
            let ty = my + (t * 1.4 - p * 4.8).sin() * (0.7 + p * 3.0) - flap * 0.6;
            canvas.pxf(tx, ty, if p < 0.35 { PINK } else { MUTED }, 3);
        }
        // Sleek swept crescent wings with refined inner fill density.
        let steps = (scale * 1.25).ceil() as i32;
        for ix in -steps..=steps {
            let u = ix as f32 / scale;
            let body = (1. - u * u).max(0.).sqrt();
            let wing_env = (1. - (u + 0.18).powi(2) * 1.85).max(0.);
            let top_e = -0.22 * scale * body - 0.36 * scale * wing_env * (0.55 + 0.45 * flap);
            let bot_e = 0.14 * scale * body
                + 0.26 * scale * (1. - (u - 0.08).powi(2) * 2.2).max(0.) * (0.48 - 0.36 * flap);
            let back_swept = -0.68 * scale * (-u - 0.08).max(0.).powf(0.85) * (0.68 + 0.32 * flap);
            let y_top = top_e.min(back_swept);
            if bot_e - y_top < 0.6 {
                continue;
            }
            let sy0 = y_top.round() as i32;
            let sy1 = bot_e.round() as i32;
            for iy in sy0..=sy1 {
                let v = (iy as f32 - y_top) / (bot_e - y_top).max(1.);
                let edge = iy == sy0 || iy == sy1 || ix == -steps || ix == steps;
                let shade = 0.64 - (v - 0.42).abs() * 0.68;
                if edge || bayer2(ix, iy) < shade {
                    let c = if edge && u > 0.10 && iy == sy0 {
                        TEXT
                    } else if v < 0.35 && u > -0.20 {
                        MINT
                    } else if v > 0.70 {
                        LILAC
                    } else {
                        PINK
                    };
                    canvas.pxf(mx + ix as f32, my + iy as f32, c, if edge { 5 } else { 4 });
                }
            }
        }
        // Twin curved cephalic fins framing the front snout.
        for side_f in [-1.0f32, 1.0] {
            canvas.line(
                mx + scale * 0.86,
                my + side_f * 1.6,
                mx + scale * 1.24,
                my + side_f * 3.1 + flap * 0.7,
                TEXT,
                5,
            );
        }

        // Flowing school of crisp tapered mini-fish gliding in the opposite direction.
        let s_lead_x = s_left + s_w + 30. - ((tick as f32 * 0.90 + 29.) % (s_w + 84.));
        let s_lead_y =
            ((sky.y - r.y) as f32 + sky.height as f32 * 0.68) * 4. + (t * 0.68 + 1.1).sin() * 3.0;
        let offsets = [
            (0., 0.),
            (9., -4.2),
            (10.5, 3.6),
            (19., -1.4),
            (21., 6.0),
            (28., -5.0),
            (30., 2.2),
        ];
        for (idx, &(ox, oy)) in offsets.iter().enumerate() {
            let fx = s_lead_x + ox;
            let fy = s_lead_y + oy + (t * 1.5 + idx as f32 * 0.9).sin() * 1.1;
            let body = if idx.is_multiple_of(3) { GOLD } else { TEXT };
            // Tapered body facing left + forked tail fin on the right.
            canvas.pxf(fx, fy, body, 4);
            canvas.pxf(fx + 1.1, fy - 0.7, body, 4);
            canvas.pxf(fx + 1.1, fy + 0.7, body, 4);
            canvas.pxf(fx + 2.4, fy, body, 4);
            canvas.pxf(fx + 3.5, fy, MINT, 3);
            canvas.pxf(fx + 4.7, fy - 1.2, MUTED, 2);
            canvas.pxf(fx + 4.7, fy + 1.2, MUTED, 2);
        }
    }

    canvas.flush_over(bg_at, dot);
}

fn sakura_scene(
    Stage { w, h, tick }: Stage,
    noise: &dyn Fn(u64) -> u32,
    dot: &mut impl FnMut(u32, u32, char, Color, Color),
) {
    // Soft moon rendered with Braille subpixels in the upper right sky.
    let radius = (h as f32 * 0.16).clamp(1.6, 3.6);
    let mcx = w as f32 * 0.78;
    let mcy = h as f32 * 0.24;
    const BITS: [[u8; 4]; 2] = [[1, 2, 4, 64], [8, 16, 32, 128]];
    for y in (mcy - radius).max(0.) as u32..((mcy + radius).ceil() as u32).min(h) {
        for x in (mcx - 2. * radius).max(0.) as u32..((mcx + 2. * radius).ceil() as u32).min(w) {
            let mut bits = 0u8;
            for (i, col) in BITS.iter().enumerate() {
                for (j, &bit) in col.iter().enumerate() {
                    let dx = (x as f32 + 0.25 + i as f32 * 0.5 - mcx) / (2. * radius);
                    let dy = (y as f32 + 0.125 + j as f32 * 0.25 - mcy) / radius;
                    let inside = dx * dx + dy * dy <= 1.0;
                    let bite = (dx + 0.45).powi(2) + (dy + 0.15).powi(2) <= 0.72;
                    if inside && !bite {
                        bits |= bit;
                    }
                }
            }
            if bits != 0 {
                dot(
                    x,
                    y,
                    char::from_u32(0x2800 + u32::from(bits)).unwrap(),
                    TEXT,
                    BG,
                );
            }
        }
    }
    // Layered misty hills + silhouette torii gate anchored on the crest.
    let hill_base = h * 4 / 5;
    for x in 0..w {
        let fx = x as f32;
        let back = (hill_base as f32 - 2. - (fx * 0.09).sin() * 2.4 - (fx * 0.03).cos() * 1.5)
            .max(1.) as u32;
        let front = (hill_base as f32 + (fx * 0.07 + 1.4).sin() * 1.8).max(2.) as u32;
        for y in back..h {
            if y >= front {
                dot(x, y, ' ', STRIPE, STRIPE);
            } else {
                dot(x, y, ' ', PANEL, PANEL);
            }
        }
    }
    if w >= 24 && h >= 10 {
        let gx = w / 3;
        let top_y = hill_base.saturating_sub(5);
        for dx in 0..9u32 {
            dot(gx + dx, top_y, '━', PINK, BG);
            if dx > 0 && dx < 8 {
                dot(gx + dx, top_y + 2, '─', PINK, BG);
            }
        }
        dot(gx, top_y, '╭', PINK, BG);
        dot(gx + 8, top_y, '╮', PINK, BG);
        for dy in 1..=5u32 {
            dot(gx + 2, top_y + dy, '┃', PINK, PANEL);
            dot(gx + 6, top_y + dy, '┃', PINK, PANEL);
        }
    }
    // Gently swaying cherry blossom petals drifting diagonally downward.
    let t = tick as f32 * 0.06;
    for i in 0..(w * h / 42 + 6).min(130) {
        let n = noise(510 + i as u64);
        let drift_y = ((n % h) + tick / (2 + n % 3)) % h;
        let sway = ((t + drift_y as f32 * 0.3 + (n % 11) as f32).sin() * 2.0).round() as i32;
        let drift_x =
            (((n >> 8) % w) as i32 + drift_y as i32 / 2 + sway).rem_euclid(w as i32) as u32;
        let (ch, fg) = match n % 7 {
            0 => ('✿', PINK),
            1 => ('❀', TEXT),
            2..=4 => ('·', PINK),
            _ => ('⋅', LILAC),
        };
        dot(drift_x, drift_y, ch, fg, BG);
    }
}

fn phosphor_scene(
    Stage { w, h, tick }: Stage,
    main: Rect,
    side: Rect,
    r: Rect,
    noise: &dyn Fn(u64) -> u32,
    dot: &mut impl FnMut(u32, u32, char, Color, Color),
) {
    if w < 4 || h < 4 {
        return;
    }
    let t = tick as f32 * 0.045;
    let mut bgs = vec![BG; (w * h) as usize];
    for y in 0..h {
        if y.is_multiple_of(4) {
            for x in 0..w {
                let idx = (y * w + x) as usize;
                bgs[idx] = PANEL;
                dot(x, y, ' ', STRIPE, PANEL);
            }
        }
    }
    let bg_at = |x: u32, y: u32| bgs[(y * w + x) as usize];

    // Quiet Tektronix-style graticule dots across the background.
    for y in (2..h).step_by(6) {
        for x in (6..w).step_by(14) {
            dot(x, y, '·', STRIPE, bg_at(x, y));
        }
    }

    let mut canvas = Canvas::new(w, h);
    let sky = hero_sky(main, side, r);
    if sky.width >= 16 && sky.height >= 9 {
        let cx = ((sky.x - r.x) as f32 + sky.width as f32 * 0.5) * 2.;
        let cy = ((sky.y - r.y) as f32 + sky.height as f32 * 0.44) * 4.;
        let rx = (sky.width as f32 * 0.34)
            .min(sky.height as f32 * 0.90)
            .max(8.);
        let ry = rx * 0.92;

        // Subtle outer calibration ring with compass ticks.
        let ring_r = rx * 1.18;
        for s in 0..96u32 {
            let a = s as f32 * std::f32::consts::TAU / 96.;
            let px = cx + a.cos() * ring_r;
            let py = cy + a.sin() * ring_r * 0.92;
            if s.is_multiple_of(2) {
                canvas.pxf(px, py, STRIPE, 1);
            }
            if s.is_multiple_of(24) {
                canvas.line(
                    px,
                    py,
                    cx + a.cos() * (ring_r + 3.2),
                    cy + a.sin() * (ring_r + 3.2) * 0.92,
                    GOLD,
                    2,
                );
            } else if s.is_multiple_of(6) {
                canvas.line(
                    px,
                    py,
                    cx + a.cos() * (ring_r + 1.5),
                    cy + a.sin() * (ring_r + 1.5) * 0.92,
                    MUTED,
                    1,
                );
            }
        }
        // Subtle crosshair ticks through the scope center.
        let axis_steps = (ring_r * 0.9).round() as i32;
        for d in (-axis_steps..=axis_steps).step_by(5) {
            if d.abs() > 3 {
                canvas.pxf(cx + d as f32, cy, STRIPE, 1);
                canvas.pxf(cx, cy + d as f32 * 0.92, STRIPE, 1);
            }
        }

        // Slowly rotating 3D harmonic torus-knot / Lissajous electron trace with phosphor decay.
        let rot = t * 0.65;
        let phase = t * 0.35 + (noise(711) % 628) as f32 * 0.01;
        let samples = 220u32;
        let mut prev: Option<(f32, f32)> = None;
        for i in 0..=samples {
            let p = i as f32 / samples as f32;
            let u = t * 1.1 + p * std::f32::consts::TAU * 1.0;
            let x3 = (3. * u + phase).sin();
            let y3 = (2. * u).sin() * 0.85;
            let z3 = (3. * u + phase).cos();
            let xr = x3 * rot.cos() + z3 * rot.sin();
            let zr = -x3 * rot.sin() + z3 * rot.cos();
            let persp = 1.0 / (2.7 - zr * 0.65);
            let px = cx + xr * rx * persp * 2.15;
            let py = cy + y3 * ry * persp * 2.15;
            let (color, prio) = if p > 0.94 {
                (TEXT, 5)
            } else if p > 0.78 {
                (MINT, 4)
            } else if p > 0.50 {
                (PINK, 3)
            } else if p > 0.24 {
                (LILAC, 2)
            } else {
                (MUTED, 1)
            };
            if let Some((lx, ly)) = prev {
                canvas.line(lx, ly, px, py, color, prio);
                if p > 0.86 {
                    canvas.line(lx, ly + 0.8, px, py + 0.8, color, prio);
                }
            }
            prev = Some((px, py));
        }
        // Bright phosphor beam head sparkle.
        if let Some((hx, hy)) = prev {
            canvas.pxf(hx, hy, GOLD, 6);
            canvas.pxf(hx + 1., hy, TEXT, 5);
            canvas.pxf(hx - 1., hy, TEXT, 5);
            canvas.pxf(hx, hy + 1., TEXT, 5);
            canvas.pxf(hx, hy - 1., TEXT, 5);
            canvas.pxf(hx + 2., hy, MINT, 4);
            canvas.pxf(hx - 2., hy, MINT, 4);
        }
    }

    // Twin-trace full-width harmonic oscilloscope wave crossing the panel seam.
    let base_sy = (h as f32 * 0.84) * 4.;
    let amp = (h as f32 * 0.14).clamp(2.2, 5.2) * 2.0;
    let sw = w * 2;
    let cursor_sx = ((tick as f32 * 1.4) % sw.max(1) as f32).round();
    for sx in 0..sw {
        let fx = sx as f32;
        let env = 0.55 + 0.45 * (fx * 0.025 + t * 0.7).sin();
        let y_main = base_sy
            + ((fx * 0.095 - t * 2.6).sin() * 0.72 + (fx * 0.21 + t * 1.4).sin() * 0.28)
                * amp
                * env;
        let y_echo = base_sy
            + ((fx * 0.095 - t * 2.6 - 0.8).sin() * 0.65 + (fx * 0.16 - t * 1.1).cos() * 0.35)
                * amp
                * 0.55;
        canvas.pxf(fx, y_echo, MUTED, 1);
        let dist = (fx - cursor_sx).abs();
        let color = if dist < 2.5 {
            GOLD
        } else if dist < 12. {
            TEXT
        } else {
            MINT
        };
        canvas.pxf(fx, y_main, color, if dist < 2.5 { 6 } else { 3 });
        if dist < 2.5 {
            canvas.pxf(fx, y_main - 1.2, GOLD, 5);
            canvas.pxf(fx, y_main + 1.2, GOLD, 5);
        }
        if sx.is_multiple_of(2) {
            canvas.pxf(fx, base_sy, STRIPE, 0);
        }
    }

    canvas.flush_over(bg_at, dot);
}

fn daybreak_scene(
    Stage { w, h, tick }: Stage,
    main: Rect,
    side: Rect,
    r: Rect,
    noise: &dyn Fn(u64) -> u32,
    dot: &mut impl FnMut(u32, u32, char, Color, Color),
) {
    if w < 4 || h < 4 {
        return;
    }
    let t = tick as f32 * 0.05;
    let wf = w as f32;
    let hf = h as f32;
    let sky = hero_sky(main, side, r);

    // Three organic rolling hills with atmospheric aerial perspective.
    let hill_far = |x: f32| {
        hf * 0.60 + (x * 0.048 + 0.5).sin() * (hf * 0.065) + (x * 0.020 + 2.0).cos() * (hf * 0.04)
    };
    let hill_mid = |x: f32| {
        hf * 0.72 + (x * 0.056 + 2.1).sin() * (hf * 0.055) + (x * 0.023 + 0.7).cos() * (hf * 0.035)
    };
    let hill_near = |x: f32| {
        hf * 0.84 + (x * 0.045 + 3.2).sin() * (hf * 0.042) + (x * 0.022).sin() * (hf * 0.028)
    };
    let pond_y = (hf * 0.90).round();

    let scx = ((sky.x - r.x) as f32 + sky.width as f32 * 0.66) * 2.;
    let sun_r = (sky.height as f32 * 0.76).clamp(9., 20.);
    let hill_sy = hill_far((scx * 0.5).clamp(0., wf - 1.)) * 4.;
    let scy = (hill_sy - sun_r * 0.52).max(sun_r + 4.);
    let sun_cx = scx * 0.5;
    let sun_cy = scy * 0.25;
    let pulse = 1.0 + (t * 0.65).sin() * 0.05;

    // Rich truecolor sunrise sky gradient + sunlit meadow & shimmering valley pond.
    let mut bgs = vec![BG; (w * h) as usize];
    for y in 0..h {
        let yf = y as f32;
        for x in 0..w {
            let xf = x as f32;
            let idx = (y * w + x) as usize;
            let f_top = hill_far(xf);
            let m_top = hill_mid(xf);
            let n_top = hill_near(xf);
            let near_sun = (1. - ((xf - sun_cx).abs() / (wf * 0.42))).clamp(0., 1.);
            let c = if yf >= pond_y && (xf / wf - 0.54).abs() < 0.34 {
                let d_p = ((yf - pond_y) / (hf - pond_y).max(1.)).clamp(0., 1.);
                let base_w = rgb_mix_t((94, 182, 232), (56, 138, 198), d_p);
                let sun_refl = (1. - ((xf - sun_cx).abs() / (wf * 0.22))).clamp(0., 1.);
                let ripple = (xf * 0.16 + t * 1.8).sin() * 0.5 + 0.5;
                to_rgb(rgb_mix_t(
                    base_w,
                    (255, 224, 134),
                    sun_refl * (0.48 + 0.38 * ripple),
                ))
            } else if yf >= n_top {
                let d = ((yf - n_top) / (hf - n_top).max(1.)).clamp(0., 1.);
                let grass = rgb3((104, 178, 82), (70, 146, 72), (44, 108, 60), d);
                to_rgb(rgb_mix_t(grass, (198, 218, 96), near_sun * (1. - d) * 0.38))
            } else if yf >= m_top {
                let d = ((yf - m_top) / (n_top - m_top).max(1.)).clamp(0., 1.);
                let olive = rgb_mix_t((122, 176, 106), (78, 138, 84), d);
                to_rgb(rgb_mix_t(
                    olive,
                    (242, 198, 122),
                    near_sun * (1. - d) * 0.44,
                ))
            } else if yf >= f_top {
                let d = ((yf - f_top) / (m_top - f_top).max(1.)).clamp(0., 1.);
                let mist = rgb_mix_t((168, 178, 198), (118, 152, 150), d);
                to_rgb(rgb_mix_t(mist, (250, 186, 152), near_sun * (1. - d) * 0.55))
            } else {
                // Cerulean morning zenith -> rose lavender -> warm golden-peach horizon.
                let v = (yf / (hf * 0.64).max(1.)).clamp(0., 1.);
                let sky_col = rgb3((96, 168, 240), (236, 180, 208), (255, 208, 134), v);
                let dist = ((xf - sun_cx) / (wf * 0.32).max(1.)).powi(2)
                    + ((yf - sun_cy) / (hf * 0.36).max(1.)).powi(2);
                let glow = (1. - dist.sqrt()).clamp(0., 1.).powf(1.6) * (0.72 * pulse);
                to_rgb(rgb_mix_t(sky_col, (255, 238, 168), glow))
            };
            bgs[idx] = c;
            dot(x, y, ' ', MUTED, c);
        }
    }
    let bg_at = |x: u32, y: u32| bgs[(y * w + x) as usize];
    let mut canvas = Canvas::new(w, h);

    // Smooth radial glowing rising sun (cream-white core -> solar gold -> coral rim) + soft rays.
    let halo_r = sun_r * 1.48 * pulse;
    let x0 = (scx - halo_r - 2.).max(0.) as i32;
    let x1 = (scx + halo_r + 2.).min(wf * 2.) as i32;
    let y0 = (scy - halo_r - 2.).max(0.) as i32;
    let y1 = (scy + sun_r).min(hf * 4.) as i32;
    for sy in y0..=y1 {
        let yf = sy as f32;
        for sx in x0..=x1 {
            let xf = sx as f32;
            if yf >= hill_far((xf * 0.5).clamp(0., wf - 1.)) * 4. {
                continue;
            }
            let dx = (xf - scx) / sun_r;
            let dy = (yf - scy) / sun_r;
            let d = (dx * dx + dy * dy).sqrt();
            if d <= 0.99 {
                let col = to_rgb(rgb3((255, 252, 224), (255, 212, 86), (255, 122, 68), d));
                if d < 0.84 || bayer2(sx, sy) < 1.1 - (d - 0.80) * 3.5 {
                    canvas.px(sx, sy, col, 2);
                }
            } else if (d - 1.42 * pulse).abs() < 0.036 && (sx + sy).rem_euclid(3) == 0 {
                canvas.px(sx, sy, Rgb(255, 182, 92), 1);
            }
        }
    }
    for b in 0..9u32 {
        let ang = -std::f32::consts::PI * (0.10 + b as f32 * 0.10) + (t * 0.18).sin() * 0.035;
        let steps = (sun_r * 0.95) as u32;
        for s in 0..steps {
            if s % 3 == 2 {
                continue;
            }
            let p = s as f32 / steps.max(1) as f32;
            let rad = sun_r * 1.14 + s as f32 * 1.4;
            let px = scx + ang.cos() * rad;
            let py = scy + ang.sin() * rad;
            if py < hill_far((px * 0.5).clamp(0., wf - 1.)) * 4. {
                canvas.pxf(px, py, rgb_mix((255, 224, 108), (255, 146, 108), p), 1);
            }
        }
    }

    // Sunlit puffy cumulus clouds (warm ivory crests, rose-lavender bellies, clear of sun).
    let cloud_specs = [
        (0.14, 0.21, 26., 0.14),
        (0.36, 0.13, 21., 0.11),
        (0.90, 0.19, 20., 0.12),
    ];
    for (c, &(anchor, y_frac, cw, spd)) in cloud_specs.iter().enumerate() {
        let drift = (tick as f32 * spd + (noise(920 + c as u64) % 40) as f32).sin() * 11.;
        let cx = ((sky.x - r.x) as f32 + sky.width as f32 * anchor) * 2. + drift;
        let cy = (hf * y_frac) * 4.;
        if (cx - scx).abs() < sun_r * 2.0 {
            continue;
        }
        let puffs = [
            (-cw * 0.34, 1.0, cw * 0.24, 3.2),
            (-cw * 0.08, -1.7, cw * 0.30, 5.2),
            (cw * 0.22, -0.5, cw * 0.25, 4.1),
            (cw * 0.42, 1.1, cw * 0.18, 2.9),
        ];
        let min_x = (cx - cw * 0.62).max(0.) as i32;
        let max_x = (cx + cw * 0.62).min(wf * 2. - 1.) as i32;
        let min_y = (cy - 7.5).max(0.) as i32;
        let max_y = (cy + 3.0).min(hf * 4. - 1.) as i32;
        for sy in min_y..=max_y {
            for sx in min_x..=max_x {
                let inside = puffs.iter().any(|&(ox, oy, rx, ry)| {
                    let dx = (sx as f32 - (cx + ox)) / rx;
                    let dy = (sy as f32 - (cy + oy)) / ry;
                    dx * dx + dy * dy <= 1.0
                });
                if inside {
                    let p = ((sy as f32 - (cy - 6.5)) / 9.5).clamp(0., 1.);
                    let col = if p < 0.45 {
                        Rgb(255, 250, 240)
                    } else if p < 0.78 {
                        Rgb(255, 214, 198)
                    } else {
                        Rgb(218, 166, 186)
                    };
                    if p > 0.78 || p < 0.25 || bayer2(sx, sy) < 0.62 {
                        canvas.px(sx, sy, col, 2);
                    }
                }
            }
        }
    }

    // Painterly sunlit crest lines along the three rolling green hills.
    for sx in 0..(w * 2) {
        let xf = sx as f32 * 0.5;
        let near_sun = (1. - ((xf - sun_cx).abs() / (wf * 0.40))).clamp(0., 1.);
        canvas.pxf(
            sx as f32,
            hill_far(xf) * 4.,
            rgb_mix((138, 164, 178), (255, 200, 146), near_sun * 0.75),
            2,
        );
        canvas.pxf(
            sx as f32,
            hill_mid(xf) * 4.,
            rgb_mix((96, 158, 88), (222, 216, 98), near_sun * 0.70),
            3,
        );
        canvas.pxf(
            sx as f32,
            hill_near(xf) * 4.,
            rgb_mix((74, 148, 72), (242, 224, 112), near_sun * 0.45),
            3,
        );
    }

    // Sunlit little pine/orchard trees tucked naturally along the mid-hill ridge.
    for tree_i in 0..(w / 13).clamp(4, 8) {
        let n = noise(940 + tree_i as u64);
        let u = (tree_i as f32 + 0.35 + (n % 30) as f32 * 0.012) / (w / 13).clamp(4, 8) as f32;
        let tx_cell = u * wf;
        // Skip right next to windmill.
        let wm_cell = (sky.x - r.x) as f32 + sky.width as f32 * 0.28;
        if (tx_cell - wm_cell).abs() < 6.0 {
            continue;
        }
        let tx = tx_cell * 2.;
        let base_sy = hill_mid(tx_cell.clamp(0., wf - 1.)) * 4. + 1.;
        let th = 5.0 + (n % 5) as f32 * 1.1;
        canvas.line(tx, base_sy, tx, base_sy - th * 0.45, Rgb(106, 70, 50), 3);
        let crown_y = base_sy - th * 0.65;
        for dy in -3i32..=2 {
            let hw = (3.4 - (dy as f32 + 0.5).abs() * 0.9).max(0.8);
            for dx in -(hw.ceil() as i32)..=(hw.ceil() as i32) {
                let sunlit = dx > 0 || dy < -1;
                canvas.pxf(
                    tx + dx as f32,
                    crown_y + dy as f32,
                    if sunlit {
                        Rgb(146, 198, 86)
                    } else {
                        Rgb(42, 108, 66)
                    },
                    4,
                );
            }
        }
    }

    // Terracotta-roofed hillside windmill with cream stone tower & rotating canvas sails.
    if sky.width >= 20 && sky.height >= 10 {
        let wx = ((sky.x - r.x) as f32 + sky.width as f32 * 0.28) * 2.;
        let base_sy = hill_mid((wx * 0.5).clamp(0., wf - 1.)) * 4. + 1.5;
        let tower_h = (sky.height as f32 * 0.88).clamp(12., 19.);
        let top_sy = base_sy - tower_h;
        // Shaded cream tower fill.
        for sy in (top_sy as i32)..=(base_sy as i32) {
            let p = ((sy as f32 - top_sy) / tower_h.max(1.)).clamp(0., 1.);
            let hw = 2.0 + p * 2.8;
            let lo = (wx - hw).round() as i32;
            let hi = (wx + hw).round() as i32;
            for sx in lo..=hi {
                let edge = sx == lo || sx == hi;
                let col = if edge {
                    Rgb(98, 66, 62)
                } else if (sx as f32) > wx {
                    Rgb(255, 240, 212)
                } else {
                    Rgb(218, 188, 168)
                };
                canvas.px(sx, sy, col, 4);
            }
        }
        // Coral-terracotta pitched cap roof.
        for dy in 0..=3i32 {
            let hw = dy as f32 * 0.9 + 0.5;
            canvas.line(
                wx - hw,
                top_sy - 3. + dy as f32,
                wx + hw,
                top_sy - 3. + dy as f32,
                Rgb(198, 76, 56),
                5,
            );
        }
        // Glowing warm cottage doorway & window.
        canvas.pxf(wx, base_sy - 1.5, Rgb(255, 206, 86), 5);
        canvas.pxf(wx, base_sy - 3.0, Rgb(146, 74, 46), 5);
        canvas.pxf(wx + 0.8, base_sy - tower_h * 0.48, Rgb(255, 224, 118), 5);

        let hub_y = top_sy + 1.4;
        let blade = tower_h * 0.86;
        let spin = t * 0.55;
        for b in 0..4u32 {
            let ang = spin + b as f32 * std::f32::consts::FRAC_PI_2;
            let ex = wx + ang.cos() * blade;
            let ey = hub_y + ang.sin() * blade;
            let px = -ang.sin() * 2.5;
            let py = ang.cos() * 2.5;
            canvas.line(wx, hub_y, ex, ey, Rgb(108, 64, 44), 6);
            canvas.line(
                wx + ang.cos() * blade * 0.28 + px,
                hub_y + ang.sin() * blade * 0.28 + py,
                ex + px,
                ey + py,
                Rgb(255, 246, 224),
                5,
            );
            for rung in [0.38, 0.58, 0.78, 0.98] {
                let rx0 = wx + ang.cos() * blade * rung;
                let ry0 = hub_y + ang.sin() * blade * rung;
                canvas.line(rx0, ry0, rx0 + px, ry0 + py, Rgb(232, 198, 148), 4);
            }
        }
        canvas.pxf(wx, hub_y, Rgb(224, 78, 62), 6);
    }

    // Swaying colorful wildflowers scattered across the sunlit near meadow.
    let flower_colors = [
        Rgb(242, 86, 102),  // poppy red
        Rgb(255, 222, 88),  // buttercup gold
        Rgb(106, 158, 246), // cornflower blue
        Rgb(255, 246, 238), // daisy white
        Rgb(246, 146, 206), // clover pink
    ];
    for fl in 0..(w / 2).clamp(16, 44) {
        let n = noise(990 + fl as u64);
        let fx = (n % (w * 2)) as f32;
        let x_cell = fx * 0.5;
        let top = hill_near(x_cell) * 4. + 2.;
        let fy = top + ((n >> 8) as f32 % (hf * 4. - top - 1.).max(2.));
        if x_cell > wf * 0.20 && x_cell < wf * 0.88 && fy > pond_y * 4. - 1. {
            continue;
        }
        let sway = (t * 1.4 + fl as f32 * 0.8).sin() * 0.9;
        let col = flower_colors[(n as usize) % flower_colors.len()];
        canvas.pxf(fx + sway, fy, col, 5);
        canvas.pxf(fx + sway + 0.9, fy, col, 4);
        canvas.pxf(fx, fy + 1.1, Rgb(36, 98, 52), 3);
    }

    // Crisp sunlit shoreline & sparkling ripples on the valley pond.
    let pond_sx0 = (wf * 0.20 * 2.) as u32;
    let pond_sx1 = (wf * 0.88 * 2.) as u32;
    canvas.line(
        pond_sx0 as f32,
        pond_y * 4.,
        pond_sx1 as f32,
        pond_y * 4.,
        Rgb(186, 224, 152),
        4,
    );
    for r_i in 0..8u32 {
        let n = noise(1040 + r_i as u64);
        let rx = pond_sx0 as f32
            + ((n as f32 + tick as f32 * 0.8) % (pond_sx1 - pond_sx0).max(1) as f32);
        let ry = (pond_y + 0.45 + (r_i % 3) as f32 * 0.45) * 4.;
        if ry < hf * 4. - 1.5 {
            canvas.line(rx, ry, rx + 5.0, ry, Rgb(255, 244, 186), 4);
        }
    }

    // Graceful dark swallows gliding across the sunlit blue-to-peach sky.
    for b in 0..5u32 {
        let n = noise(960 + b as u64);
        let span = wf * 2. + 32.;
        let bx = ((n % 120) as f32 + tick as f32 * (0.58 + (b % 2) as f32 * 0.16)) % span - 16.;
        let by = (hf * (0.15 + (b as f32) * 0.082)) * 4. + (t * 0.95 + b as f32).sin() * 2.2;
        let flap = (t * 2.1 + b as f32 * 1.4).sin() * 2.8;
        let ink = Rgb(62, 42, 68);
        canvas.line(
            bx - 5.2,
            by - flap,
            bx - 2.2,
            by - 1.1 + flap * 0.25,
            ink,
            5,
        );
        canvas.line(bx - 2.2, by - 1.1 + flap * 0.25, bx, by + 0.5, ink, 5);
        canvas.line(bx, by + 0.5, bx + 2.2, by - 1.1 + flap * 0.25, ink, 5);
        canvas.line(
            bx + 2.2,
            by - 1.1 + flap * 0.25,
            bx + 5.2,
            by - flap,
            ink,
            5,
        );
    }

    // Fluttering colorful butterflies & drifting golden pollen motes.
    for bf in 0..2u32 {
        let n = noise(1060 + bf as u64);
        let bx = (n % (w * 2)) as f32 * 0.5 + (t * 0.8 + bf as f32 * 2.4).sin() * 18. + wf * 0.35;
        let bx = bx.rem_euclid(wf * 2.);
        let by = (hf * 0.78) * 4. + (t * 1.6 + bf as f32 * 1.9).cos() * 6.;
        let wing_col = if bf == 0 {
            Rgb(255, 168, 52)
        } else {
            Rgb(96, 206, 255)
        };
        let beat = if (tick / 2 + bf).is_multiple_of(2) {
            1.4
        } else {
            0.6
        };
        canvas.pxf(bx - beat, by - 0.8, wing_col, 6);
        canvas.pxf(bx + beat, by - 0.8, wing_col, 6);
        canvas.pxf(bx, by, Rgb(68, 44, 38), 6);
    }
    for i in 0..(w * h / 95 + 6).min(30) {
        let n = noise(1080 + i as u64);
        let px = ((n % (w * 2)) as f32 + (t * 0.7 + i as f32).sin() * 3.0).rem_euclid(wf * 2.);
        let py = (hf * 4. - ((n >> 8) as f32 + tick as f32 * 0.45) % (hf * 3.4)).max(2.);
        canvas.pxf(
            px,
            py,
            if i.is_multiple_of(2) {
                Rgb(255, 242, 162)
            } else {
                Rgb(255, 252, 232)
            },
            2,
        );
    }

    canvas.flush_over(bg_at, dot);
}

fn ultraviolet_scene(
    Stage { w, h, tick }: Stage,
    main: Rect,
    side: Rect,
    r: Rect,
    noise: &dyn Fn(u64) -> u32,
    dot: &mut impl FnMut(u32, u32, char, Color, Color),
) {
    if w < 4 || h < 4 {
        return;
    }
    let sky = hero_sky(main, side, r);
    let wf = w as f32;
    let hf = h as f32;
    let horizon = (h * 58 / 100).clamp(4, h.saturating_sub(3));
    let hor_sy = horizon as f32 * 4.;
    let vp_x = ((sky.x - r.x) as f32 + sky.width as f32 * 0.5) * 2.;
    let vp_cell_x = vp_x * 0.5;
    let sun_r = (horizon as f32 * 2.35)
        .min(sky.width as f32 * 0.58)
        .clamp(8., 22.);
    let sun_cy = hor_sy - sun_r * 0.18;

    // Sculpted twin synthwave mountain silhouettes flanking a central sunset valley.
    let ridge_far: [(f32, f32); 11] = [
        (0.00, 0.72),
        (0.11, 0.44),
        (0.22, 0.65),
        (0.32, 0.52),
        (0.42, 0.90),
        (0.50, 0.96),
        (0.58, 0.90),
        (0.69, 0.48),
        (0.79, 0.68),
        (0.90, 0.40),
        (1.00, 0.70),
    ];
    let ridge_at = |x: f32| {
        let u = (x / wf.max(1.)).clamp(0., 1.);
        horizon as f32 * (0.58 + 0.42 * sample_ridge(u, &ridge_far))
    };

    let mut bgs = vec![BG; (w * h) as usize];
    for y in 0..h {
        for x in 0..w {
            let idx = (y * w + x) as usize;
            if y >= horizon {
                bgs[idx] = PANEL;
            } else if y >= ridge_at(x as f32).ceil() as u32 {
                bgs[idx] = STRIPE;
            }
            if bgs[idx] != BG {
                dot(x, y, ' ', MUTED, bgs[idx]);
            }
        }
    }
    let bg_at = |x: u32, y: u32| bgs[(y * w + x) as usize];
    let mut canvas = Canvas::new(w, h);

    // Quiet twilight stars above the mountain silhouette.
    for i in 0..(w * horizon / 52 + 4).min(90) {
        let n = noise(1100 + i as u64);
        let sx = n % w;
        let sy = (n >> 10) % horizon.max(1);
        if (sy as f32) >= ridge_at(sx as f32) - 0.5 {
            continue;
        }
        let dx = (sx as f32 * 2. - vp_x) / (sun_r * 1.15);
        let dy = (sy as f32 * 4. - sun_cy) / (sun_r * 1.15);
        if dx * dx + dy * dy < 1.25 {
            continue;
        }
        let (ch, fg) = match ((n >> 5) + tick / 7) % 13 {
            0 => ('✧', TEXT),
            1 | 12 => ('∙', LILAC),
            _ => ('·', MUTED),
        };
        dot(sx, sy, ch, fg, BG);
    }

    // Subtle high shooting star curving across the upper violet sky.
    let flight = (tick + noise(1188) % 160) % 160;
    if flight < 22 {
        let sx = wf * 2. * (22 - flight) as f32 / 22.;
        let sy = hor_sy * 0.14 + flight as f32 * 0.8;
        canvas.line(sx, sy, sx + 11., sy - 2.6, LILAC, 3);
        canvas.pxf(sx, sy, TEXT, 5);
    }

    // Classic sliced Outrun sunset rendered cleanly in Braille subpixels.
    let slice_phase = (tick as f32 * 0.03).fract();
    let sx0 = (vp_x - sun_r - 1.).max(0.) as i32;
    let sx1 = (vp_x + sun_r + 1.).min(wf * 2.) as i32;
    let sy0 = (sun_cy - sun_r - 1.).max(0.) as i32;
    let sy1 = hor_sy as i32;
    for sy in sy0..sy1 {
        let norm_y = ((sy as f32 - (sun_cy - sun_r)) / (2. * sun_r)).clamp(0., 1.);
        if norm_y > 0.45 {
            let band = (norm_y - 0.45) * 7.8 + slice_phase * 0.7;
            let gap = 0.16 + (norm_y - 0.45) * 0.58;
            if band.fract() < gap {
                continue;
            }
        }
        let fg = if norm_y < 0.36 {
            GOLD
        } else if norm_y < 0.68 {
            PINK
        } else {
            LILAC
        };
        for sx in sx0..=sx1 {
            if (sy as f32) >= ridge_at((sx as f32 * 0.5).clamp(0., wf - 1.)) * 4. {
                continue;
            }
            let dx = (sx as f32 - vp_x) / sun_r;
            let dy = (sy as f32 - sun_cy) / sun_r;
            if dx * dx + dy * dy <= 1.0 {
                canvas.px(sx, sy, fg, 2);
            }
        }
    }

    // Crisp rim-lit mountain ridge contour with soft skirt down to cell fill.
    for sx in 0..(w * 2) {
        let xf = sx as f32 * 0.5;
        let ry = ridge_at(xf) * 4.;
        let near_sun = (xf - vp_cell_x).abs() < (sun_r * 0.85);
        let rim = if near_sun { PINK } else { LILAC };
        canvas.pxf(sx as f32, ry, rim, 4);
        let r_end = (ridge_at(xf).ceil() * 4.) as i32;
        for py in (ry.round() as i32 + 1)..r_end {
            if bayer2(sx as i32, py) < 0.35 {
                canvas.px(sx as i32, py, MUTED, 1);
            }
        }
    }

    // True pinhole-projected perspective neon grid scrolling smoothly toward viewer.
    let floor_sh = (hf * 4. - hor_sy).max(8.);
    let focal = floor_sh * 0.72;
    let scroll = (tick as f32 * 0.042).fract();
    // Straight radial meridian lanes fanning out from the vanishing point.
    for lane in -9i32..=9 {
        let end_x = vp_x + lane as f32 * (wf * 0.25);
        let c = if lane.abs() <= 2 {
            PINK
        } else if lane.abs() <= 5 {
            LILAC
        } else {
            MUTED
        };
        canvas.line(vp_x, hor_sy, end_x, hf * 4. - 1., c, 2);
    }
    // Smooth 1/z receding cross-lines spaced cleanly (never piling into a solid brick near horizon).
    let mut last_sy = hf * 4. + 100.;
    for k in 0..16u32 {
        let z = k as f32 + 1.0 - scroll;
        let sy = hor_sy + focal / (z + 0.15);
        if sy >= hf * 4. {
            continue;
        }
        if sy <= hor_sy + 3.0 || (last_sy - sy) < 4.5 {
            continue;
        }
        last_sy = sy;
        let c = if z < 2.2 {
            MINT
        } else if z < 4.8 {
            LILAC
        } else {
            PINK
        };
        canvas.line(0., sy, wf * 2. - 1., sy, c, if z < 2.2 { 4 } else { 3 });
    }
    // Subtle sun reflection shimmer strictly near the horizon water/road edge.
    for d in 0..3u32 {
        let sy = hor_sy + 2.5 + d as f32 * 3.5;
        let base_half = sun_r * (0.48 - d as f32 * 0.12);
        let shimmer = base_half * (0.72 + 0.28 * (tick as f32 * 0.28 + d as f32 * 1.9).sin());
        canvas.line(
            vp_x - shimmer,
            sy,
            vp_x + shimmer,
            sy,
            if d == 0 { GOLD } else { PINK },
            4,
        );
    }
    // Razor-sharp horizon laser seam.
    canvas.line(0., hor_sy, wf * 2. - 1., hor_sy, PINK, 5);

    canvas.flush_over(bg_at, dot);
}

fn glacier_scene(
    Stage { w, h, tick }: Stage,
    main: Rect,
    side: Rect,
    r: Rect,
    noise: &dyn Fn(u64) -> u32,
    dot: &mut impl FnMut(u32, u32, char, Color, Color),
) {
    if w < 4 || h < 4 {
        return;
    }
    let t = tick as f32 * 0.048;
    let wf = w as f32;
    let hf = h as f32;
    let sky = hero_sky(main, side, r);
    let water_y = (hf * 0.78).round().clamp(3., hf - 2.);
    let far_pts: [(f32, f32); 8] = [
        (0.00, 0.70),
        (0.14, 0.42),
        (0.28, 0.66),
        (0.45, 0.30),
        (0.60, 0.61),
        (0.75, 0.26),
        (0.89, 0.53),
        (1.00, 0.67),
    ];
    let near_pts: [(f32, f32); 7] = [
        (0.00, 0.84),
        (0.18, 0.54),
        (0.34, 0.80),
        (0.51, 0.46),
        (0.67, 0.78),
        (0.84, 0.56),
        (1.00, 0.79),
    ];
    let far_y = |x: f32| water_y * (0.40 + 0.60 * sample_ridge(x / wf.max(1.), &far_pts));
    let near_y = |x: f32| water_y * (0.52 + 0.48 * sample_ridge(x / wf.max(1.), &near_pts));
    let peaks = [(0.18, 0.34), (0.51, 0.67), (0.84, 1.00)];

    // Vivid arctic sky gradient with translucent shimmering aurora curtains, sunlit/shaded
    // alpine peaks, and a rich turquoise-cobalt mirror lake with inverted peak colors.
    let mut bgs = vec![BG; (w * h) as usize];
    for y in 0..h {
        let yf = y as f32;
        for x in 0..w {
            let xf = x as f32;
            let u = xf / wf.max(1.);
            let idx = (y * w + x) as usize;
            let fy = far_y(xf);
            let ny = near_y(xf);
            let col = if yf >= water_y {
                let d = ((yf - water_y) / (hf - water_y).max(1.)).clamp(0., 1.);
                let base_lake = rgb3((74, 186, 214), (48, 138, 188), (32, 96, 152), d);
                // Sample inverted peak silhouette into the rippling mirror lake!
                let wave = (t * 1.4 + yf * 1.3 + xf * 0.14).sin() * (0.5 + d * 1.4);
                let mx = (xf + wave).clamp(0., wf - 1.);
                let peak_h = (water_y - near_y(mx)).max(0.);
                let refl_y = water_y + peak_h * 0.68;
                let mut wc = base_lake;
                if yf < refl_y {
                    let mu = mx / wf.max(1.);
                    let shaded = peaks.iter().any(|&(pk, end)| mu >= pk && mu <= end);
                    let tip = ((yf - water_y) / (refl_y - water_y).max(1.)).clamp(0., 1.);
                    let peak_col = if shaded {
                        (66, 114, 178)
                    } else {
                        rgb_mix_t((222, 244, 255), (255, 198, 214), tip * 0.72)
                    };
                    let mix = (1. - d * 0.55) * 0.48;
                    wc = rgb_mix_t(wc, peak_col, mix);
                }
                to_rgb(wc)
            } else if yf >= ny {
                let d = ((yf - ny) / (water_y - ny).max(1.)).clamp(0., 1.);
                let shaded = peaks.iter().any(|&(pk, end)| {
                    let spur = pk + (end - pk) * 0.24 * d;
                    u >= spur && u <= end
                });
                if shaded {
                    // Rich glacial cobalt-indigo shadow with subtle ice-cyan sheen.
                    let base = rgb3((96, 148, 214), (66, 110, 174), (48, 86, 146), d);
                    to_rgb(base)
                } else {
                    // Crisp sunlit snow alabaster with warm rose alpenglow near the summit.
                    let base = rgb3((252, 232, 238), (226, 244, 255), (176, 216, 242), d);
                    to_rgb(base)
                }
            } else if yf >= fy {
                let d = ((yf - fy) / (water_y - fy).max(1.)).clamp(0., 1.);
                let misty = rgb_mix_t((246, 206, 224), (118, 162, 214), d * 0.85 + 0.15);
                to_rgb(misty)
            } else {
                // Vivid alpine cerulean zenith -> crystalline aqua -> rose-peach alpenglow horizon.
                let v = (yf / (water_y * 0.90).max(1.)).clamp(0., 1.);
                let mut sky_c = rgb3((88, 150, 226), (144, 208, 248), (248, 208, 222), v);
                // Smooth translucent dancing aurora ribbons in the upper sky.
                let band0 = water_y * 0.25 + (xf * 0.095 + t * 0.9).sin() * (hf * 0.075);
                let band1 = water_y * 0.36 + (xf * 0.072 - t * 0.7 + 1.8).sin() * (hf * 0.065);
                let a0 = (1. - ((yf - band0).abs() / 3.2)).clamp(0., 1.);
                let a1 = (1. - ((yf - band1).abs() / 2.8)).clamp(0., 1.);
                if a0 > 0.01 {
                    let aur0 = rgb_mix_t(
                        (72, 242, 202),
                        (108, 224, 255),
                        (xf / wf + t * 0.1).sin() * 0.5 + 0.5,
                    );
                    sky_c = rgb_mix_t(sky_c, aur0, a0 * 0.34);
                }
                if a1 > 0.01 {
                    let aur1 = rgb_mix_t(
                        (192, 134, 252),
                        (255, 132, 206),
                        (xf * 0.05 - t * 0.3).cos() * 0.5 + 0.5,
                    );
                    sky_c = rgb_mix_t(sky_c, aur1, a1 * 0.28);
                }
                to_rgb(sky_c)
            };
            bgs[idx] = col;
            dot(x, y, ' ', MUTED, col);
        }
    }
    let bg_at = |x: u32, y: u32| bgs[(y * w + x) as usize];
    let mut canvas = Canvas::new(w, h);

    // Radiant low polar sun & prismatic ice-crystal parhelion halo.
    let hcx = ((sky.x - r.x) as f32 + sky.width as f32 * 0.24) * 2.;
    let hcy = ((sky.y - r.y) as f32 + sky.height as f32 * 0.22) * 4.;
    let hr = (sky.height as f32 * 0.56).clamp(7., 13.);
    let core_r = (hr * 0.38).clamp(2.6, 4.6);
    for dy in -(core_r.ceil() as i32)..=(core_r.ceil() as i32) {
        for dx in -(core_r.ceil() as i32)..=(core_r.ceil() as i32) {
            let d = ((dx * dx + dy * dy) as f32).sqrt() / core_r;
            if d <= 1.0 && (d < 0.72 || bayer2(dx, dy) < 1.1 - d * 0.65) {
                let col = if d < 0.45 {
                    Rgb(255, 252, 224)
                } else if d < 0.76 {
                    Rgb(255, 212, 112)
                } else {
                    Rgb(255, 152, 168)
                };
                canvas.pxf(hcx + dx as f32, hcy + dy as f32, col, 4);
            }
        }
    }
    for s in 0..84u32 {
        let a = s as f32 * std::f32::consts::TAU / 84. + t * 0.08;
        let on_arc = a.sin().abs() < 0.22;
        if s.is_multiple_of(2) || on_arc {
            let col = if on_arc {
                Rgb(255, 168, 198)
            } else {
                rgb_mix((96, 232, 255), (222, 152, 252), a.cos() * 0.5 + 0.5)
            };
            canvas.pxf(
                hcx + a.cos() * hr,
                hcy + a.sin() * hr * 0.88,
                col,
                if on_arc { 3 } else { 2 },
            );
        }
    }
    for side_s in [-1.0f32, 1.0] {
        canvas.pxf(hcx + side_s * hr * 1.16, hcy, Rgb(255, 216, 158), 3);
        canvas.pxf(hcx + side_s * hr * 1.32, hcy, Rgb(255, 164, 206), 2);
    }

    // Crisp luminous aurora shimmer filaments tracing the upper curtains.
    for band_i in 0..2u32 {
        let base_f = if band_i == 0 { 0.25 } else { 0.36 };
        let phase = if band_i == 0 { 0.0 } else { 1.8 };
        let freq = if band_i == 0 { 0.048 } else { 0.036 };
        let spd = if band_i == 0 { 0.9 } else { -0.7 };
        for sx in (0..(w * 2)).step_by(3) {
            let xf = sx as f32 * 0.5;
            let wave = (xf * freq * 2. + t * spd + phase).sin();
            let base_sy = (water_y * base_f + wave * (hf * 0.075)) * 4.;
            let ray_h = 3.0 + (xf * 0.21 + t * 0.8 + phase).sin().abs() * 5.0;
            for step in 0..(ray_h as i32) {
                let sy = base_sy - step as f32 * 1.1;
                if sy > 1.
                    && sy < water_y * 4. * 0.52
                    && bayer2(sx as i32, sy as i32) < 0.62 - step as f32 * 0.09
                {
                    let col = if band_i == 0 {
                        rgb_mix(
                            (82, 248, 212),
                            (124, 226, 255),
                            (sx as f32 * 0.04 + t).sin() * 0.5 + 0.5,
                        )
                    } else {
                        rgb_mix(
                            (204, 138, 255),
                            (255, 152, 214),
                            (sx as f32 * 0.03 - t).cos() * 0.5 + 0.5,
                        )
                    };
                    canvas.pxf(sx as f32, sy, col, 1);
                }
            }
        }
    }

    // Crisp sunlit alpenglow crests & icy glacial shadow crevasses on the alpine peaks.
    let w_sy = water_y * 4.;
    for sx in 0..(w * 2) {
        let xf = sx as f32 * 0.5;
        let u = xf / wf.max(1.);
        let fy = far_y(xf);
        let far_glow = (u > 0.34 && u < 0.45) || (u > 0.65 && u < 0.75);
        canvas.pxf(
            sx as f32,
            fy * 4.,
            if far_glow {
                Rgb(255, 208, 216)
            } else {
                Rgb(198, 228, 252)
            },
            2,
        );
        let ny = near_y(xf);
        let sunlit_spur =
            (u > 0.08 && u < 0.18) || (u > 0.41 && u < 0.51) || (u > 0.75 && u < 0.84);
        canvas.pxf(
            sx as f32,
            ny * 4.,
            if sunlit_spur {
                Rgb(255, 224, 228)
            } else {
                Rgb(126, 206, 242)
            },
            5,
        );
        // Subtle luminous cyan crevasse highlights inside the cobalt shadow flanks.
        let in_shadow = peaks.iter().any(|&(pk, end)| u >= pk && u <= end);
        let ny_i = ny * 4.;
        if in_shadow {
            for sy in (ny_i.round() as i32 + 2)..(w_sy as i32 - 3) {
                if (sx as i32 + sy * 2).rem_euclid(11) == 0 && bayer2(sx as i32, sy) < 0.45 {
                    canvas.px(sx as i32, sy, Rgb(134, 216, 248), 2);
                }
            }
        }
    }
    for &(px, end_x) in &peaks {
        let top_x = px * wf * 2.;
        let top_y = near_y(px * wf) * 4.;
        let drift = (end_x - px) * 0.24 * wf * 2.;
        canvas.line(
            top_x,
            top_y,
            top_x + drift,
            w_sy - 2.,
            Rgb(232, 248, 255),
            5,
        );
    }

    // Evergreen snow-dusted spruce timberline framing the fjord shoreline!
    let tree_count = (w / 4).clamp(12, 28);
    for ti in 0..tree_count {
        let n = noise(1450 + ti as u64);
        let tx = (ti as f32 + 0.25 + (n % 50) as f32 * 0.01) * wf * 2. / tree_count as f32;
        let th = 4.0 + (n % 4) as f32 * 1.4;
        for row_t in 0..=(th as i32) {
            let p = row_t as f32 / th.max(1.);
            let hw = (p * 2.5).max(0.4);
            let sy = w_sy - th + row_t as f32;
            let col = if row_t == 0 || (p < 0.45 && (ti + row_t as u32).is_multiple_of(3)) {
                Rgb(236, 248, 255)
            } else if p < 0.55 {
                Rgb(52, 136, 122)
            } else {
                Rgb(28, 92, 86)
            };
            canvas.line(tx - hw, sy, tx + hw, sy, col, 4);
        }
    }

    // Calm turquoise fjord shoreline, shimmering reflections & drifting ice floes.
    canvas.line(0., w_sy, wf * 2. - 1., w_sy, Rgb(208, 246, 255), 5);
    let water_h_sub = (hf * 4. - w_sy).max(6.);
    for dy in (2..water_h_sub as u32).step_by(2) {
        let sy = w_sy + dy as f32;
        let depth = dy as f32 / water_h_sub;
        let shift = (t * 1.15 + dy as f32 * 0.6).sin() * (1.2 + depth * 2.8);
        for sx in (0..(w * 2)).step_by(2) {
            let xf = sx as f32 * 0.5;
            let peak_h = (water_y - near_y(xf)).max(0.);
            let refl_h = peak_h * 0.52 * 4.;
            if dy as f32 <= refl_h && !(sx / 2 + dy).is_multiple_of(3) {
                let is_tip = dy as f32 > refl_h * 0.72;
                let col = if is_tip {
                    Rgb(255, 206, 222)
                } else {
                    Rgb(156, 228, 252)
                };
                canvas.pxf(sx as f32 + shift, sy, col, 2);
            }
        }
    }
    // Two slowly drifting glacial ice floes with cyan submerged edges.
    for floe in 0..2u32 {
        let span = wf * 2. + 36.;
        let fx =
            ((floe as f32 * span * 0.5 + tick as f32 * (0.28 + floe as f32 * 0.12)) % span) - 18.;
        let fy = w_sy + 4.5 + floe as f32 * 5.2;
        if fy < hf * 4. - 2. {
            canvas.line(fx, fy, fx + 12., fy, Rgb(240, 250, 255), 5);
            canvas.line(fx + 1., fy + 1.1, fx + 11., fy + 1.1, Rgb(86, 224, 246), 4);
        }
    }

    // Two soaring alpine eagles riding thermals cleanly in the open blue sky.
    for b in 0..2u32 {
        let n = noise(1490 + b as u64);
        let span = wf * 2. + 28.;
        let bx =
            ((n % 80) as f32 + wf * 0.95 + tick as f32 * (0.48 + b as f32 * 0.14)) % span - 14.;
        let by = (hf * (0.14 + b as f32 * 0.10)) * 4. + (t * 0.8 + b as f32).sin() * 1.8;
        let flap = (t * 1.4 + b as f32 * 2.1).sin() * 2.2;
        let ink = Rgb(28, 52, 86);
        canvas.line(bx - 5.5, by - flap, bx - 2.2, by - 0.9, ink, 5);
        canvas.line(bx - 2.2, by - 0.9, bx, by + 0.4, ink, 5);
        canvas.line(bx, by + 0.4, bx + 2.2, by - 0.9, ink, 5);
        canvas.line(bx + 2.2, by - 0.9, bx + 5.5, by - flap, ink, 5);
    }

    // Luminous sparkling multi-depth snowfall (pure white, glacier cyan & rose alpenglow flecks).
    for i in 0..(w * h / 38 + 8).min(125) {
        let n = noise(1500 + i as u64);
        let speed = 1 + n % 3;
        let sy = ((n % h) + tick / (1 + speed)) % h;
        let sway = ((t * 0.8 + sy as f32 * 0.28 + (n % 7) as f32).sin() * 1.2).round() as i32;
        let sx = (((n >> 9) % w) as i32 + sway + (sy as i32 / 4)).rem_euclid(w as i32) as u32;
        let (ch, fg) = match n % 7 {
            0 => ('∘', Rgb(255, 255, 255)),
            1 => ('∙', Rgb(212, 246, 255)),
            2 => ('·', Rgb(255, 224, 236)),
            3..=4 => ('·', Rgb(244, 252, 255)),
            _ => ('⠂', Rgb(218, 240, 255)),
        };
        if (sy as f32) < water_y {
            dot(sx, sy, ch, fg, bg_at(sx, sy));
        }
    }

    canvas.flush_over(bg_at, dot);
}

// Braille gives two by four subpixels per terminal cell. Project the rings
// as two tilted ellipses with a narrow gap and hide the far arc behind the disk.
fn saturn(cx: f32, cy: f32, radius: f32, dot: &mut impl FnMut(u32, u32, char, Color, Color)) {
    const BITS: [[u8; 4]; 2] = [[1, 2, 4, 64], [8, 16, 32, 128]];
    for y in (cy - 1.5 * radius) as u32..(cy + 1.5 * radius).ceil() as u32 {
        for x in (cx - 4.6 * radius) as u32..(cx + 4.6 * radius).ceil() as u32 {
            let mut bits = 0u8;
            let mut ink = MUTED;
            let mut ring = false;
            for (i, col) in BITS.iter().enumerate() {
                for (j, &bit) in col.iter().enumerate() {
                    let dx = (x as f32 + 0.25 + i as f32 * 0.5 - cx) / (2. * radius);
                    let dy = (y as f32 + 0.125 + j as f32 * 0.25 - cy) / radius;
                    let u = 0.96 * dx - 0.28 * dy;
                    let v = 0.28 * dx + 0.96 * dy;
                    let disk = u * u + 1.18 * v * v;
                    let orbit = u * u + 16. * v * v;
                    if (disk > 1. || v > 0.)
                        && ((1.55..3.35).contains(&orbit) || (3.68..4.8).contains(&orbit))
                    {
                        bits |= bit;
                        ring = true;
                    } else if disk <= 1. && !(v > 0. && (1.2..5.4).contains(&orbit)) {
                        let light = 0.78 * (1. - disk).sqrt() - 0.48 * dx - 0.28 * dy;
                        ink = if light > 0.63 {
                            TEXT
                        } else if light > 0.18 {
                            LILAC
                        } else {
                            MUTED
                        };
                        if light > 0. || (i + j) % 2 == 0 {
                            bits |= bit;
                        }
                    }
                }
            }
            if bits != 0 {
                let glyph = char::from_u32(0x2800 + u32::from(bits)).unwrap();
                dot(x, y, glyph, if ring { MINT } else { ink }, BG);
            }
        }
    }
}

#[cfg(test)]
mod scene_tests {
    use super::*;
    use crate::media::Config;
    use ratatui::{backend::TestBackend, Terminal};

    #[test]
    fn bars_have_distinct_constant_vertical_colors() {
        let mut app = App::new(Config::default());
        app.player.song = Some(Song::default());
        app.player.levels = [1.; 24];
        let mut term = Terminal::new(TestBackend::new(36, 8)).unwrap();
        term.draw(|f| visualizer(f, &app, f.area())).unwrap();
        let buf = term.backend().buffer();
        for x in 1..35 {
            assert_eq!(buf[(x, 0)].fg, buf[(x, 7)].fg);
            if x > 1 {
                assert_ne!(buf[(x, 0)].fg, buf[(x - 1, 0)].fg);
            }
        }
    }
    #[test]
    fn skyline_and_train_cross_the_panel_seam() {
        let mut app = App::new(Config::default());
        let mut term = Terminal::new(TestBackend::new(90, 20)).unwrap();
        app.c.theme = 1;
        let seam = 30;
        let left = Rect::new(0, 2, seam, 18);
        let right = Rect::new(seam, 8, 90 - seam, 12);
        app.frame = 2 * (seam as usize - 10);
        term.draw(|f| scenery(f, &app, [left, right])).unwrap();
        let buf = term.backend().buffer();
        let track = (8..20).find(|&y| buf[(0, y)].symbol() == "━").unwrap();
        assert!((0..90).all(|x| buf[(x, track)].symbol() == "━"));
        assert_eq!(buf[(seam - 1, track - 1)].bg, LILAC);
        assert_eq!(buf[(seam, track - 1)].bg, LILAC);
        assert_eq!(buf[(seam, 6)].bg, Color::Reset);
    }
    #[test]
    fn all_themes_render_distinct_animated_scenes() {
        let mut app = App::new(Config::default());
        app.seed = 42;
        let mut term = Terminal::new(TestBackend::new(90, 24)).unwrap();
        let mut snapshots = Vec::new();
        for theme in 0..crate::media::THEMES.len() {
            app.c.theme = theme;
            app.frame = 12;
            term.draw(|f| scenery(f, &app, [f.area(), Rect::default()]))
                .unwrap();
            let frame_a = term.backend().buffer().clone();
            app.frame = 48;
            term.draw(|f| scenery(f, &app, [f.area(), Rect::default()]))
                .unwrap();
            let frame_b = term.backend().buffer().clone();
            assert_ne!(frame_a, frame_b, "theme {theme} should animate");
            snapshots.push(frame_a);
        }
        for i in 0..snapshots.len() {
            for j in (i + 1)..snapshots.len() {
                assert_ne!(
                    snapshots[i], snapshots[j],
                    "themes {i} and {j} must render distinct scenes"
                );
            }
        }
    }
    #[test]
    fn planet_has_rings_and_fits_the_open_panel() {
        let mut app = App::new(Config::default());
        app.seed = 42;
        let mut term = Terminal::new(TestBackend::new(74, 18)).unwrap();
        term.draw(|f| scenery(f, &app, [Rect::new(0, 0, 74, 18), Rect::default()]))
            .unwrap();
        let buf = term.backend().buffer();
        assert!(buf.content.iter().any(|cell| cell.fg == MINT));
        assert!(buf.content.iter().any(|cell| cell.fg == TEXT));
        assert!((0..18).all(|y| buf[(0, y)].fg != MINT && buf[(73, y)].fg != MINT));
    }
}
