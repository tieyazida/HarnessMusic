import SwiftUI

struct PlayerView: View {
    @EnvironmentObject private var playback: PlaybackManager
    @EnvironmentObject private var favorites: FavoritesStore
    @Environment(\.dismiss) private var dismiss
    @State private var dragValue: Double?

    var body: some View {
        ZStack {
            Theme.background.ignoresSafeArea()
            if let song = playback.current {
                VStack(spacing: 18) {
                    header

                    AsyncImage(url: song.picURL) { phase in
                        if let image = phase.image {
                            image.resizable().aspectRatio(contentMode: .fill)
                        } else {
                            RoundedRectangle(cornerRadius: 18).fill(Theme.card)
                                .overlay(Image(systemName: "music.note").font(.system(size: 48)).foregroundStyle(Theme.secondaryText))
                        }
                    }
                    .frame(maxWidth: 300, maxHeight: 300)
                    .aspectRatio(1, contentMode: .fit)
                    .clipShape(RoundedRectangle(cornerRadius: 18))
                    .shadow(color: .black.opacity(0.5), radius: 20, y: 10)
                    .padding(.horizontal, 28)

                    VStack(spacing: 4) {
                        Text(song.name).font(.system(size: 19, weight: .semibold)).lineLimit(1)
                        Text(song.artist).font(.system(size: 13)).foregroundStyle(Theme.secondaryText).lineLimit(1)
                    }
                    .padding(.horizontal, 28)

                    lyricView

                    progress
                    controls
                    Spacer(minLength: 8)
                }
                .padding(.top, 8)
            }
        }
    }

    private var header: some View {
        HStack {
            Button { dismiss() } label: {
                Image(systemName: "chevron.down").font(.system(size: 17, weight: .semibold))
            }
            Spacer()
            Text("正在播放").font(.system(size: 13)).foregroundStyle(Theme.secondaryText)
            Spacer()
            Button {
                if let song = playback.current { favorites.toggle(song) }
            } label: {
                Image(systemName: (playback.current.map { favorites.contains($0) } ?? false) ? "heart.fill" : "heart")
                    .foregroundStyle((playback.current.map { favorites.contains($0) } ?? false) ? Theme.red : .primary)
            }
        }
        .padding(.horizontal, 24)
        .padding(.top, 16)
    }

    @ViewBuilder
    private var lyricView: some View {
        let idx = playback.lyricIndex(at: playback.currentTime)
        if playback.lyric.isEmpty {
            Text("暂无歌词").font(.system(size: 13)).foregroundStyle(Theme.secondaryText)
                .frame(height: 64)
        } else {
            VStack(spacing: 6) {
                if let idx, idx > 0 {
                    Text(playback.lyric[idx - 1].text).font(.system(size: 13)).foregroundStyle(Theme.secondaryText.opacity(0.6)).lineLimit(1)
                }
                if let idx {
                    Text(playback.lyric[idx].text).font(.system(size: 16, weight: .medium)).lineLimit(2).multilineTextAlignment(.center)
                }
                if let idx, idx + 1 < playback.lyric.count {
                    Text(playback.lyric[idx + 1].text).font(.system(size: 13)).foregroundStyle(Theme.secondaryText.opacity(0.6)).lineLimit(1)
                }
            }
            .frame(height: 74)
            .padding(.horizontal, 28)
            .animation(.easeInOut(duration: 0.25), value: idx)
        }
    }

    private var progress: some View {
        VStack(spacing: 2) {
            Slider(
                value: Binding(
                    get: { dragValue ?? playback.currentTime },
                    set: { dragValue = $0 }
                ),
                in: 0...max(playback.duration, 1),
                onEditingChanged: { editing in
                    if !editing, let v = dragValue {
                        playback.seek(to: v)
                        dragValue = nil
                    }
                }
            )
            .tint(Theme.red)

            HStack {
                Text(timeText(dragValue ?? playback.currentTime))
                Spacer()
                Text(timeText(playback.duration))
            }
            .font(.system(size: 11))
            .foregroundStyle(Theme.secondaryText)
        }
        .padding(.horizontal, 28)
    }

    private var controls: some View {
        HStack(spacing: 36) {
            Button { playback.previous() } label: {
                Image(systemName: "backward.fill").font(.system(size: 26))
            }
            Button { playback.toggle() } label: {
                ZStack {
                    Circle().fill(Theme.red).frame(width: 68, height: 68)
                    Image(systemName: playback.isPlaying ? "pause.fill" : "play.fill")
                        .font(.system(size: 26))
                        .foregroundStyle(.white)
                        .offset(x: playback.isPlaying ? 0 : 2)
                }
            }
            Button { playback.next(auto: false) } label: {
                Image(systemName: "forward.fill").font(.system(size: 26))
            }
        }
        .foregroundStyle(.primary)
        .padding(.bottom, 12)
    }

    private func timeText(_ seconds: Double) -> String {
        guard seconds.isFinite, seconds >= 0 else { return "0:00" }
        let total = Int(seconds)
        return String(format: "%d:%02d", total / 60, total % 60)
    }
}
