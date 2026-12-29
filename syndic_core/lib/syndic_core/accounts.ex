defmodule SyndicCore.Accounts do
  @moduledoc """
  Account registration, unique 8-char PIN provisioning, and Token + Device ID authentication.
  """

  import Ecto.Query
  alias Ecto.Multi
  alias SyndicCore.Repo
  alias SyndicCore.Accounts.{User, UserToken}
  alias SyndicCore.Events.{Outbox, Types}

  @pin_alphabet ~c"23456789ABCDEFGHJKLMNPQRSTUVWXYZ"

  # Jeda minimum (detik) antar penulisan `last_seen_at` agar setiap request tidak
  # memicu UPDATE ke DB.
  @last_seen_throttle_seconds 60

  @doc """
  Generates an 8-character uppercase alphanumeric PIN (excluding ambiguous 0/O/1/I).
  """
  def generate_pin do
    1..8
    |> Enum.map(fn _ -> Enum.random(@pin_alphabet) end)
    |> List.to_string()
  end

  def register_user(attrs) do
    pin = generate_unique_pin()
    attrs_with_pin = Map.put(attrs, "pin", pin)

    result =
      Multi.new()
      |> Multi.insert(:user, User.registration_changeset(%User{}, attrs_with_pin))
      |> Outbox.append(:user_registered, fn %{user: user} ->
        %{
          event_type: Types.user_registered(),
          aggregate_type: "user",
          aggregate_id: user.id,
          actor_id: user.id,
          payload: %{
            user_id: user.id,
            pin: user.pin,
            display_name: user.display_name
          }
        }
      end)
      |> Repo.transaction()

    case result do
      {:ok, %{user: user}} ->
        Outbox.notify_relay()
        {:ok, user}

      {:error, :user, changeset, _} ->
        {:error, changeset}

      {:error, _step, reason, _} ->
        {:error, reason}
    end
  end

  def authenticate(email, password, device_id, device_name \\ "unknown")
      when is_binary(email) and is_binary(password) and is_binary(device_id) do
    normalized_email = email |> String.trim() |> String.downcase()
    user = Repo.get_by(User, email: normalized_email)

    if user && Pbkdf2.verify_pass(password, user.password_hash) do
      token = Base.url_encode64(:crypto.strong_rand_bytes(32), padding: false)
      now = DateTime.utc_now()

      result =
        Multi.new()
        |> Multi.insert(
          :token,
          UserToken.changeset(%UserToken{}, %{
            user_id: user.id,
            token: token,
            device_id: device_id,
            device_name: device_name,
            last_seen_at: now
          })
        )
        |> Outbox.append(:user_authenticated, fn %{token: user_token} ->
          %{
            event_type: Types.user_authenticated(),
            aggregate_type: "user",
            aggregate_id: user.id,
            actor_id: user.id,
            payload: %{
              user_id: user.id,
              device_id: user_token.device_id,
              device_name: user_token.device_name
            }
          }
        end)
        |> Repo.transaction()

      case result do
        {:ok, %{token: user_token}} ->
          Outbox.notify_relay()
          {:ok, user, user_token}

        {:error, _step, reason, _} ->
          {:error, reason}
      end
    else
      Pbkdf2.no_user_verify()
      record_login_failed(normalized_email, device_id)
      {:error, :invalid_credentials}
    end
  end

  def verify_token(token, device_id \\ nil) when is_binary(token) do
    SyndicCore.FastCache.fetch({:verify_token, token, device_id}, 5_000, fn ->
      query =
        from t in UserToken,
          join: u in assoc(t, :user),
          where: t.token == ^token and is_nil(t.revoked_at),
          preload: [user: u]

      query =
        if is_binary(device_id) and device_id != "" do
          from [t, u] in query, where: t.device_id == ^device_id
        else
          query
        end

      case Repo.one(query) do
        %UserToken{user: user} = user_token -> {:ok, user, user_token}
        nil -> {:error, :unauthorized}
      end
    end)
  end

  def get_user(id), do: Repo.get(User, id)

  def update_fcm_token(%UserToken{} = user_token, fcm_token) do
    Repo.transaction(fn ->
      Repo.update_all(
        from(token in UserToken,
          where: token.fcm_token == ^fcm_token and token.id != ^user_token.id
        ),
        set: [fcm_token: nil]
      )

      case Repo.update(UserToken.changeset(user_token, %{fcm_token: fcm_token})) do
        {:ok, updated} -> updated
        {:error, changeset} -> Repo.rollback(changeset)
      end
    end)
  end

  @doc """
  Menandai aktivitas pengguna dengan memperbarui `last_seen_at`. Dipanggil dari
  jalur request terautentikasi agar waktu "terakhir dilihat" mencerminkan
  aktivitas terbaru, bukan hanya saat login/update profil. Penulisan dibatasi
  (throttled) dan error DB diabaikan agar tidak mengganggu request.
  """
  def touch_last_seen(%User{} = user) do
    now = DateTime.utc_now()

    if is_nil(user.last_seen_at) or
         DateTime.diff(now, user.last_seen_at, :second) >= @last_seen_throttle_seconds do
      Task.Supervisor.start_child(SyndicCore.TaskSupervisor, fn ->
        from(u in User, where: u.id == ^user.id)
        |> Repo.update_all(set: [last_seen_at: now])
      end)

      %{user | last_seen_at: now}
    else
      user
    end
  end

  def get_user_by_pin(pin) when is_binary(pin) do
    Repo.get_by(User, pin: String.upcase(String.trim(pin)))
  end

  defp record_login_failed(email, device_id) do
    Multi.new()
    |> Outbox.append(:auth_login_failed, %{
      event_type: Types.auth_login_failed(),
      aggregate_type: "auth",
      aggregate_id: email,
      payload: %{email: email, device_id: device_id}
    })
    |> Repo.transaction()

    Outbox.notify_relay()
  end

  defp generate_unique_pin do
    pin = generate_pin()

    if Repo.exists?(from u in User, where: u.pin == ^pin) do
      generate_unique_pin()
    else
      pin
    end
  end
end
