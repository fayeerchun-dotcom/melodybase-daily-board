package com.melodybase.game.dto;

/** The immutable fields needed for the public ranking view. */
public record LeaderboardEntry(int rank, String nickname, String username, int score,
                               double accuracy, int maxCombo, String rating) {}
