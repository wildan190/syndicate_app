defmodule SyndicCore.Consumers.CircleFanoutConsumer do
  @moduledoc """
  Realtime Fan-out Consumer: pushes privacy-filtered presence and profile updates to Phoenix Channels.
  (Chat messages, ACKs, and deletions are broadcast directly by `SyndicCore.Relay` on commit
  for minimum latency.)
  """

  use GenServer
  @behaviour SyndicCore.Events.Consumer

  import Ecto.Query
  alias SyndicCore.Repo
  alias SyndicCore.Accounts.User
  alias SyndicCore.Events.{Bus, Consumer, Envelope, Types}

  @consumer_name "circle_fanout_consumer"

  def start_link(opts \\ []) do
    GenServer.start_link(__MODULE__, opts, name: __MODULE__)
  end

  @impl true
  def init(_opts) do
    Bus.subscribe(Types.presence_changed())
    Bus.subscribe(Types.profile_updated())
    {:ok, %{}}
  end

  @impl true
  def handle_info({:domain_event, %Envelope{} = envelope}, state) do
    Consumer.process_idempotently(@consumer_name, envelope, &handle_event/1)
    {:noreply, state}
  end

  @impl SyndicCore.Events.Consumer
  def handle_event(%Envelope{event_type: event_type, payload: payload}) do
    cond do
      event_type == Types.presence_changed() ->
        # Presence dikirim hanya ke penerima yang diizinkan oleh setelan privacy
        # target (per-topik `user:<id>`), bukan ke lobby publik, agar status
        # online/offline seseorang tidak bocor ke pengguna yang tidak berhak.
        broadcast_presence_change(payload)
        :ok

      event_type == Types.profile_updated() ->
        # Perubahan profil (foto/nama/status) disebarkan realtime ke kontak dan
        # sesama anggota circle agar klien tidak menampilkan data basi (mis.
        # display picture lama setelah pengguna mengganti foto).
        broadcast_profile_update(payload)
        :ok

      true ->
        :ok
    end
  end

  defp broadcast_presence_change(payload) do
    user_id = Map.get(payload, "user_id") || Map.get(payload, :user_id)

    case SyndicCore.Accounts.get_user(user_id) do
      nil ->
        :ok

      target ->
        self_view = SyndicCore.Privacy.public_user(target, target)

        outbound = %{
          user_id: target.id,
          pin: target.pin,
          presence: self_view.presence,
          last_seen_at: self_view.last_seen_at
        }

        Enum.each(SyndicCore.Privacy.presence_audience(target), fn viewer_id ->
          SyndicCoreWeb.Endpoint.broadcast!("user:#{viewer_id}", "presence_updated", outbound)
        end)
    end
  end

  # Payload profil sudah disaring per pemirsa (bio/presence/last_seen boleh
  # disembunyikan), sehingga pemirsa dimuat dalam satu batch query.
  defp broadcast_profile_update(payload) do
    user_id = Map.get(payload, "user_id") || Map.get(payload, :user_id)

    case SyndicCore.Accounts.get_user(user_id) do
      nil ->
        :ok

      target ->
        viewer_ids = SyndicCore.Privacy.profile_audience(target)

        if viewer_ids != [] do
          viewers_by_id =
            from(u in User, where: u.id in ^viewer_ids)
            |> Repo.all()
            |> Map.new(&{&1.id, &1})

          Enum.each(viewer_ids, fn viewer_id ->
            if viewer = Map.get(viewers_by_id, viewer_id) do
              SyndicCoreWeb.Endpoint.broadcast!(
                "user:#{viewer_id}",
                "profile_updated",
                SyndicCore.Privacy.public_user(target, viewer)
              )
            end
          end)
        end
    end
  end
end
