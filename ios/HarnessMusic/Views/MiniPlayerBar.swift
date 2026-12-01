import SwiftUI

struct MiniPlayerBar: View {
    @EnvironmentObject private var playback: PlaybackManager

    var body: some View {
        if let song = playback.current {
            HStack(spacing: 10) {
                AsyncImage(url: song.picURL) { phase in
                    if let image = phase.image {
                        image.resizable().aspectRatio(contentMode: .fill)
                    } else {
                        Rectangle().fill(Theme.card)
                    }
                }
                .frame(width: 40, height: 40)
                .clipShape(Circle())

                VStack(alignment: .leading, spacing: 2) {
                    Text(song.name).font(.system(size: 14)).lineLimit(1)
                    Text(song.artist).font(.system(size: 11)).foregroundStyle(Theme.secondaryText).lineLimit(1)
                }
                Spacer()
                Button { playback.toggle() } label: {
                    Image(systemName: playback.isPlaying ? "pause.fill" : "play.fill").font(.system(size: 18))
                }
                .buttonStyle(.plain)
                Button { playback.next(auto: false) } label: {
                    Image(systemName: "forward.fill").font(.system(size: 15))
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 12)
            .frame(height: 58)
            .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 14))
            .contentShape(Rectangle())
            .onTapGesture { playback.showPlayer = true }
        }
    }
}
