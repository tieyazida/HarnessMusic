import SwiftUI

struct QueueView: View {
    @EnvironmentObject private var playback: PlaybackManager
    @State private var editMode: EditMode = .inactive

    var body: some View {
        NavigationStack {
            ZStack {
                Theme.background.ignoresSafeArea()
                if playback.queue.isEmpty {
                    VStack(spacing: 10) {
                        Image(systemName: "list.bullet").font(.largeTitle)
                        Text("播放队列是空的").font(.footnote)
                    }
                    .foregroundStyle(Theme.secondaryText)
                } else {
                    List {
                        ForEach(Array(playback.queue.enumerated()), id: \.element.id) { index, song in
                            HStack(spacing: 10) {
                                if index == playback.index {
                                    Image(systemName: "waveform").foregroundStyle(Theme.red)
                                }
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(song.name)
                                        .font(.system(size: 15))
                                        .foregroundStyle(index == playback.index ? Theme.red : .primary)
                                        .lineLimit(1)
                                    Text(song.artist).font(.system(size: 12)).foregroundStyle(Theme.secondaryText).lineLimit(1)
                                }
                            }
                            .listRowBackground(Theme.background)
                            .contentShape(Rectangle())
                            .onTapGesture { playback.play(at: index) }
                        }
                        .onMove { from, to in
                            guard let source = from.first else { return }
                            let target = to > source ? to - 1 : to
                            playback.move(from: source, to: target)
                        }
                        .onDelete { offsets in
                            offsets.sorted(by: >).forEach { playback.remove(at: $0) }
                        }
                    }
                    .listStyle(.plain)
                    .scrollContentBackground(.hidden)
                    .environment(\.editMode, $editMode)
                }
            }
            .navigationTitle("播放队列")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(editMode == .active ? "完成" : "排序") {
                        withAnimation { editMode = editMode == .active ? .inactive : .active }
                    }
                    .disabled(playback.queue.isEmpty)
                }
            }
        }
    }
}
