# Texas Hold'em Arena

A real-time multiplayer poker platform. Sign in, open a table, and play No-Limit Texas
Hold'em for chips against friends or bots.

**Java 21 · Spring Boot 4 · WebSocket/STOMP · PostgreSQL · Redis · React 19 + TypeScript · Docker · GitHub Actions**

![One hand against three bots, from the deal to the showdown: calling before the flop, betting half the pot, and the pot being awarded](docs/demo.gif)

| Your turn, with your hand named as you play | Showdown |
|---|---|
| ![A four-seat table on the flop: community cards, the pot, two folded bots, the player's hole cards labelled "Ten high", and an action bar with Fold, Call and Raise](docs/screenshots/table-your-turn.png) | ![Showdown: the winning five cards lit on the board and in the winner's hand, the pot awarded, and each seat's result](docs/screenshots/table-showdown.png) |

| Final standings with rating changes | Hand-by-hand history |
|---|---|
| ![Final standings for all four seats: placement, net chips and rating before and after](docs/screenshots/results.png) | ![Match history: standings, then each hand's board, pot, shown cards and results](docs/screenshots/history.png) |

## Features

- **Texas Hold'em** — blinds, four betting streets, fold / check / call / raise / all-in,
  side pots, and a 25-second turn clock.
- **Real-time multiplayer** — 2–6 seats per table; every action is pushed to all players
  over WebSocket.
- **Bots** — fill empty seats with bots that play pot odds, occasionally bluff, and call
  lighter against a player who keeps going all-in.
- **Chip wallet** — a persistent balance with a daily bonus and a full transaction history.
- **Ratings and history** — Elo ratings, a leaderboard, and a hand-by-hand log of every match.
- **Accounts** — registration and sign-in with BCrypt-hashed passwords and JWT sessions.
- **Table feel** — synthesised sound effects for cards, chips, checks and wins (with a mute
  button), and your current hand named from the deal onwards ("Pair of Kings").
- **Reconnects** — reload the page or lose your connection and you return to your seat.

## How to play

1. Create a table: pick the blinds (2/4 up to 50/100), the number of hands and the seats.
   The buy-in is 50 big blinds and is taken from your wallet when the match starts.
2. Invite friends with the table link, or add bots.
3. Each hand you get two hole cards. Bet across the pre-flop, flop, turn and river; the best
   five-card hand out of seven wins the pot.
4. The match ends after the last hand, or when one player has all the chips. Your stack goes
   back to your wallet and your rating is updated.

## Architecture

```mermaid
flowchart LR
    UI[React + TypeScript SPA] -- REST /api --> NGINX[nginx]
    UI <-- WebSocket /ws --> NGINX
    NGINX <--> APP[Spring Boot server<br/>rooms, game rules, wallet, matches]
    APP --> ENGINE[engine module<br/>cards + hand evaluator]
    APP --> PG[(PostgreSQL<br/>users, wallets, matches)]
    APP --> REDIS[(Redis<br/>leaderboard)]
```

| Layer | Technology |
|---|---|
| Game engine | Plain Java 21: cards, deck, best-five-of-seven hand evaluator |
| API | Spring Boot 4 (Web MVC, WebSocket/STOMP, Security, Validation) |
| Auth | JWT (HS256) for both REST and WebSocket, BCrypt passwords |
| Data | PostgreSQL 17 with Flyway migrations; Redis 8 sorted set for the leaderboard |
| Web client | React 19, TypeScript, Vite, `@stomp/stompjs` |
| Tests | JUnit, Testcontainers, Awaitility, Vitest |
| Delivery | Docker Compose, GitHub Actions |

## Running it

### With Docker

```bash
cp .env.example .env          # then set JWT_SECRET, e.g. to the output of: openssl rand -base64 48
docker compose --profile app up --build
```

Open <http://localhost:8088>. API docs are at <http://localhost:8088/swagger-ui.html>.

### For development

Requires JDK 21+, Node 22+ and Docker.

```bash
docker compose up -d                 # PostgreSQL on :5433 and Redis on :6380
./gradlew :server:bootRun            # API on :8080
cd web && npm install && npm run dev # client on :5173
```

To try multiplayer alone, sign in as a second user in a private window, or add bots.

## Tests

```bash
./gradlew build            # 247 backend tests (unit + integration)
cd web && npm run test     # 254 client tests (logic + components)
```

Integration tests run against real PostgreSQL and Redis through Testcontainers, and include
two WebSocket clients playing a whole match. A property test plays 1,000 random matches and
checks that chips are always conserved and hidden cards never leak.

### Load simulation

```bash
./gradlew :server:loadTest -Prooms=500
```

Two WebSocket players and a bot per room, each room playing a three-hand match:

| Rooms | WebSocket clients | Matches stored | p50 | p95 | p99 |
|---|---|---|---|---|---|
| 100 | 200 | 100 / 100 | 8.5 ms | 27 ms | 47 ms |
| 500 | 1,000 | 500 / 500 | 3.4 ms | 53 ms | 164 ms |

Measured on a single laptop (Apple M4) running the clients, server and databases together.

## Project layout

```
engine/   Game rules in plain Java: cards, deck, hand evaluator
server/   Spring Boot application: auth, rooms, game, wallet, matches, leaderboard
web/      React + TypeScript client and nginx config
docker-compose.yml          PostgreSQL + Redis, and the full stack with --profile app
.github/workflows/ci.yml    Build, test and image checks
```

## License

[MIT](LICENSE)
