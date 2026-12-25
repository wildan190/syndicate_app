defmodule SyndicCoreWeb.UserSocket do
  use Phoenix.Socket

  alias SyndicCore.Accounts

  channel "circle:*", SyndicCoreWeb.CircleChannel
  channel "presence:*", SyndicCoreWeb.CircleChannel
  channel "direct:*", SyndicCoreWeb.CircleChannel
  channel "user:*", SyndicCoreWeb.CircleChannel

  @impl true
  def connect(%{"token" => token} = params, socket, _connect_info) do
    device_id = Map.get(params, "device_id")

    case Accounts.verify_token(token, device_id) do
      {:ok, user, _user_token} ->
        # Koneksi hidup = pengguna ONLINE (PresenceTracker mem-broadcast
        # transisi presence & last_seen ke audiens yang diizinkan privacy).
        SyndicCore.PresenceTracker.track_online(self(), user.id)
        {:ok, assign(socket, :current_user, user)}

      {:error, _} ->
        :error
    end
  end

  def connect(_params, _socket, _connect_info), do: :error

  @impl true
  def id(socket), do: "user_socket:#{socket.assigns.current_user.id}"

  # Catatan: penutupan socket (disconnect / crash) tidak perlu hook terminate —
  # PresenceTracker memantau proses socket lewat Process.monitor dan menurunkan
  # ref-count saat prosesnya mati, lalu mem-broadcast transisi offline.
end
