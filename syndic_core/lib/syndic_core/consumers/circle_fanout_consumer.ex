defmodule SyndicCore.Consumers.CircleFanoutConsumer do
  @moduledoc """
  Realtime Fan-out Consumer: pushes circle messages, ACKs, and presence updates to Phoenix Channels.
  """

  use GenServer
  @behaviour SyndicCore.Events.Consumer

  alias SyndicCore.Events.{Bus, Consumer, Envelope, Types}

  @consumer_name "circle_fanout_consumer"

  def start_link(opts \\ []) do
    GenServer.start_link(__MODULE__, opts, name: __MODULE__)
  end

  @impl true
  def init(_opts) do
    Bus.subscribe(Types.message_sent())
    Bus.subscribe(Types.message_acked())
    Bus.subscribe(Types.message_deleted())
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
    room_type = Map.get(payload, "room_type") || Map.get(payload, :room_type) || "circle"

    room_id =
      Map.get(payload, "room_id") || Map.get(payload, :room_id) ||
        Map.get(payload, "circle_id") || Map.get(payload, :circle_id)

    room = %{type: room_type, id: room_id}

    cond do
      event_type == Types.message_sent() and not is_nil(room_id) ->
        SyndicCoreWeb.Endpoint.broadcast!(SyndicCore.Rooms.topic(room), "new_message", payload)
        :ok

      event_type == Types.message_acked() and not is_nil(room_id) ->
        SyndicCoreWeb.Endpoint.broadcast!(SyndicCore.Rooms.topic(room), "message_acked", payload)
        :ok

      event_type == Types.message_deleted() and not is_nil(room_id) ->
        SyndicCoreWeb.Endpoint.broadcast!(
          SyndicCore.Rooms.topic(room),
          "message_deleted",
          payload
        )

        :ok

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
        # public_user(target, target) mengembalikan presence efektif
        # (memperhitungkan koneksi socket) beserta last_seen_at terbaru.
        self_view = SyndicCore.Privacy.public_user(target, target)

        Enum.each(SyndicCore.Privacy.presence_audience(target), fn viewer_id ->
          SyndicCoreWeb.Endpoint.broadcast!("user:#{viewer_id}", "presence_updated", %{
            user_id: target.id,
            pin: target.pin,
            presence: self_view.presence,
            last_seen_at: self_view.last_seen_at
          })
        end)
    end
  end

  # Payload profil sudah disaring per pemirsa (bio/presence/last_seen boleh
  # disembunyikan), sehingga broadcast dikirim satu-per-pemirsa.
  defp broadcast_profile_update(payload) do
    user_id = Map.get(payload, "user_id") || Map.get(payload, :user_id)

    case SyndicCore.Accounts.get_user(user_id) do
      nil ->
        :ok

      target ->
        Enum.each(SyndicCore.Privacy.profile_audience(target), fn viewer_id ->
          viewer = SyndicCore.Accounts.get_user(viewer_id)

          if viewer do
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
