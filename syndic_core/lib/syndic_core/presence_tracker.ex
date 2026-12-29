defmodule SyndicCore.PresenceTracker do
  @moduledoc """
  Pelacak koneksi socket per pengguna (multi-perangkat, ref-counted).

  Lookup `online?/1` dilayani langsung oleh ETS lock-free (`:read_concurrency`),
  sedangkan penulisan DB (`last_seen_at` & outbox event) dijalankan asinkron lewat
  `SyndicCore.TaskSupervisor` agar GenServer tidak pernah terblokir oleh Postgres.
  """

  use GenServer

  import Ecto.Query
  alias Ecto.Multi
  alias SyndicCore.Repo
  alias SyndicCore.Accounts.User
  alias SyndicCore.Events.{Outbox, Types}

  @ets_table :syndic_presence_online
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

  @doc "True bila pengguna punya minimal satu socket websocket hidup (O(1) lock-free ETS)."
  def online?(user_id) when is_binary(user_id) do
    case :ets.lookup(@ets_table, user_id) do
      [{^user_id, count}] when count > 0 -> true
      _ -> false
    end
  rescue
    ArgumentError -> false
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
    :ets.new(@ets_table, [
      :set,
      :public,
      :named_table,
      read_concurrency: true
    ])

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
        new_count = Map.get(state.counts, user_id, 0) + 1
        was_zero = new_count == 1
        :ets.insert(@ets_table, {user_id, new_count})

        state = %{
          monitors: Map.put(state.monitors, key, ref),
          counts: Map.put(state.counts, user_id, new_count)
        }

        if was_zero do
          Task.Supervisor.start_child(SyndicCore.TaskSupervisor, fn ->
            emit_transition(user_id, :online)
          end)
        end

        schedule_heartbeat(user_id)
        {:noreply, state}
    end
  end

  def handle_cast({:offline, pid, user_id}, state) do
    state = drop_socket(state, pid, user_id)
    {:noreply, state}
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
      Task.Supervisor.start_child(SyndicCore.TaskSupervisor, fn ->
        touch_last_seen(user_id)
      end)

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
        new_count = max(Map.get(state.counts, user_id, 0) - 1, 0)

        counts =
          if new_count == 0 do
            :ets.delete(@ets_table, user_id)

            Task.Supervisor.start_child(SyndicCore.TaskSupervisor, fn ->
              emit_transition(user_id, :offline)
            end)

            Map.delete(state.counts, user_id)
          else
            :ets.insert(@ets_table, {user_id, new_count})
            Map.put(state.counts, user_id, new_count)
          end

        %{monitors: monitors, counts: counts}
    end
  end

  defp schedule_heartbeat(user_id) do
    Process.send_after(self(), {:heartbeat, user_id}, @heartbeat_ms)
  end

  defp emit_transition(user_id, :online) do
    case Repo.get(User, user_id) do
      nil -> :ok
      user -> publish_presence_event(user, normalize_online(user.presence))
    end
  end

  defp emit_transition(user_id, :offline) do
    case Repo.get(User, user_id) do
      nil ->
        :ok

      user ->
        touch_last_seen(user_id)
        publish_presence_event(user, "offline")
    end
  end

  defp touch_last_seen(user_id) do
    now = DateTime.utc_now()

    from(u in User, where: u.id == ^user_id)
    |> Repo.update_all(set: [last_seen_at: now])
  end

  defp publish_presence_event(%User{} = user, effective_presence) do
    now = DateTime.utc_now()

    Multi.new()
    |> Multi.update(:user, Ecto.Changeset.change(user, last_seen_at: now))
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
