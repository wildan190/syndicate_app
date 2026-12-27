defmodule SyndicCore.PresenceTracker do
  @moduledoc """
  Pelacak koneksi socket per pengguna (multi-perangkat, ref-counted).

  Setiap `SyndicCoreWeb.UserSocket` yang berhasil diautentikasi mendaftarkan
  dirinya di sini. Transisi 0 -> 1 socket menandai pengguna ONLINE, dan
  1 -> 0 socket menandai OFFLINE. Kedua transisi:

    * memperbarui `users.last_seen_at`,
    * menerbitkan event domain `profiles.presence_changed` lewat Transactional
      Outbox (diteruskan realtime oleh `CircleFanoutConsumer` ke audiens
      yang diizinkan setelan privacy).

  `effective_presence/1` menggabungkan status manual (available/busy/away/brb)
  dengan status koneksi: bila tidak ada socket hidup, pengguna selalu tampak
  `offline` apa pun nilai kolom `presence`.
  """

  use GenServer

  alias Ecto.Changeset
  alias Ecto.Multi
  alias SyndicCore.Repo
  alias SyndicCore.Accounts.User
  alias SyndicCore.Events.{Outbox, Types}

  @heartbeat_ms 60_000

  # ---------------------------------------------------------------- API

  def start_link(opts \\ []) do
    GenServer.start_link(__MODULE__, opts, name: __MODULE__)
  end

  @doc "Dipanggil UserSocket saat koneksi websocket berhasil diautentikasi."
  def track_online(socket_pid, user_id) when is_binary(user_id) do
    GenServer.cast(__MODULE__, {:online, socket_pid, user_id})
  end

  @doc "Dipanggil UserSocket saat koneksi websocket ditutup (termasuk terminate/2)."
  def track_offline(socket_pid, user_id) when is_binary(user_id) do
    GenServer.cast(__MODULE__, {:offline, socket_pid, user_id})
  end

  @doc "True bila pengguna punya minimal satu socket websocket hidup."
  def online?(user_id) when is_binary(user_id) do
    GenServer.call(__MODULE__, {:online?, user_id})
  end

  @doc """
  Presence efektif untuk ditampilkan ke pemirsa: status manual selama pengguna
  punya koneksi hidup, dan selalu `offline` saat tidak ada koneksi.
  """
  def effective_presence(%User{} = user) do
    if online?(user.id), do: normalize_online(user.presence), else: "offline"
  end

  defp normalize_online(presence) when presence in [nil, "", "offline"], do: "available"
  defp normalize_online(presence) when is_binary(presence), do: presence

  # ------------------------------------------------------------- Server

  @impl true
  def init(_opts) do
    {:ok, %{monitors: %{}, counts: %{}}}
  end

  @impl true
  def handle_cast({:online, pid, user_id}, state) do
    key = {pid, user_id}

    case Map.has_key?(state.monitors, key) do
      true ->
        {:noreply, state}

      false ->
        ref = Process.monitor(pid)
        was_zero = Map.get(state.counts, user_id, 0) == 0

        state = %{
          monitors: Map.put(state.monitors, key, ref),
          counts: Map.update(state.counts, user_id, 1, &(&1 + 1))
        }

        if was_zero, do: emit_transition(user_id, :online)
        schedule_heartbeat(user_id)

        {:noreply, state}
    end
  end

  def handle_cast({:offline, pid, user_id}, state) do
    state = drop_socket(state, pid, user_id)
    {:noreply, state}
  end

  @impl true
  def handle_call({:online?, user_id}, _from, state) do
    {:reply, Map.get(state.counts, user_id, 0) > 0, state}
  end

  @impl true
  def handle_info({:DOWN, _ref, :process, pid, _reason}, state) do
    keys =
      state.monitors
      |> Enum.filter(fn {{p, _uid}, _ref} -> p == pid end)
      |> Enum.map(fn {{p, uid}, _ref} -> {p, uid} end)

    state =
      Enum.reduce(keys, state, fn {p, uid}, acc -> drop_socket(acc, p, uid) end)

    {:noreply, state}
  end

  def handle_info({:heartbeat, user_id}, state) do
    if Map.get(state.counts, user_id, 0) > 0 do
      touch_last_seen(user_id)
      schedule_heartbeat(user_id)
    end

    {:noreply, state}
  end

  # ------------------------------------------------------------ Helpers

  defp drop_socket(state, pid, user_id) do
    key = {pid, user_id}

    case Map.pop(state.monitors, key) do
      {nil, _} ->
        state

      {ref, monitors} ->
        Process.demonitor(ref, [:flush])
        counts = Map.update(state.counts, user_id, 0, &max(&1 - 1, 0))
        counts = if counts[user_id] == 0, do: Map.delete(counts, user_id), else: counts

        if counts[user_id] == 0 do
          emit_transition(user_id, :offline)
        end

        %{monitors: monitors, counts: counts}
    end
  end

  defp schedule_heartbeat(user_id) do
    Process.send_after(self(), {:heartbeat, user_id}, @heartbeat_ms)
  end

  # Tulis transisi presence sebagai domain event lewat outbox agar konsumen
  # realtime (CircleFanoutConsumer) menyebarkannya ke audiens yang berhak.
  defp emit_transition(user_id, :online) do
    case Repo.get(User, user_id) do
      nil ->
        :ok

      user ->
        publish_presence_event(user, normalize_online(user.presence))
    end
  end

  defp emit_transition(user_id, :offline) do
    case Repo.get(User, user_id) do
      nil ->
        :ok

      user ->
        Repo.update!(Changeset.change(user, last_seen_at: DateTime.utc_now()))
        publish_presence_event(user, "offline")
    end
  end

  defp touch_last_seen(user_id) do
    case Repo.get(User, user_id) do
      nil -> :ok
      user -> Repo.update!(Changeset.change(user, last_seen_at: DateTime.utc_now()))
    end
  end

  defp publish_presence_event(%User{} = user, effective_presence) do
    now = DateTime.utc_now()

    Multi.new()
    |> Multi.update(:user, Changeset.change(user, last_seen_at: now))
    |> Outbox.append(:presence_changed, fn %{user: updated} ->
      %{
        event_type: Types.presence_changed(),
        aggregate_type: "user",
        aggregate_id: updated.id,
        actor_id: updated.id,
        payload: %{
          user_id: updated.id,
          pin: updated.pin,
          presence: effective_presence,
          last_seen_at: updated.last_seen_at || now
        }
      }
    end)
    |> Repo.transaction()

    Outbox.notify_relay()
  end
end
