defmodule SyndicCore.Directs do
  @moduledoc """
  Domain chat pribadi (2 orang). Circle hanya untuk chat grup — percakapan
  satu-lawan-satu hidup di tabel `direct_chats` dan TIDAK lagi memakai circles.
  """

  import Ecto.Query
  alias SyndicCore.Repo
  alias SyndicCore.Accounts.User
  alias SyndicCore.Directs.DirectChat
  alias SyndicCore.Pin

  @doc """
  Cari chat direct untuk pasangan `user` & `target_user_id`; buat bila belum ada.
  Idempoten, aman dipanggil berulang dari kedua sisi percakapan.
  """
  def ensure_direct_chat(%User{id: user_id}, target_user_id) do
    cond do
      user_id == target_user_id ->
        {:error, :cannot_chat_with_self}

      is_nil(Repo.get(User, target_user_id)) ->
        {:error, :not_found}

      not Pin.accepted?(user_id, target_user_id) ->
        {:error, :contact_required}

      true ->
        existing = find_by_pair(user_id, target_user_id)

        case existing do
          %DirectChat{} = chat ->
            {:ok, preload_users(chat)}

          nil ->
            # Simpan pasangan TERURUT (user_a < user_b) agar satu unique index
            # (user_a_id, user_b_id) cukup menjamin satu chat per pasangan user,
            # siapa pun yang memastikan chat-nya lebih dulu.
            {low_id, high_id} =
              if user_id <= target_user_id,
                do: {user_id, target_user_id},
                else: {target_user_id, user_id}

            %DirectChat{}
            |> DirectChat.changeset(%{user_a_id: low_id, user_b_id: high_id})
            |> Repo.insert()
            |> case do
              {:ok, chat} ->
                {:ok, preload_users(chat)}

              {:error, %Ecto.Changeset{} = cs} ->
                # Kemungkinan race dua perangkat memastikan chat yang sama:
                # coba ambil kembali chat yang sudah ada.
                case find_by_pair(user_id, target_user_id) do
                  %DirectChat{} = chat -> {:ok, preload_users(chat)}
                  nil -> {:error, cs}
                end

              {:error, reason} ->
                {:error, reason}
            end
        end
    end
  end

  @doc "Daftar chat direct milik `user`, dengan kedua user ter-preload."
  def list_user_directs(%User{id: user_id}) do
    from(d in DirectChat,
      where: d.user_a_id == ^user_id or d.user_b_id == ^user_id,
      order_by: [desc: d.updated_at],
      preload: [:user_a, :user_b]
    )
    |> Repo.all()
  end

  @doc "True bila `user_id` peserta chat direct `direct_chat_id`."
  def participant?(direct_chat_id, user_id) when is_binary(direct_chat_id) do
    Repo.exists?(
      from d in DirectChat,
        where:
          d.id == ^direct_chat_id and
            (d.user_a_id == ^user_id or d.user_b_id == ^user_id)
    )
  end

  def allowed_participant?(direct_chat_id, user_id) when is_binary(direct_chat_id) do
    case Repo.get(DirectChat, direct_chat_id) do
      %DirectChat{} = chat when chat.user_a_id == user_id or chat.user_b_id == user_id ->
        peer_id = if chat.user_a_id == user_id, do: chat.user_b_id, else: chat.user_a_id
        Pin.accepted?(user_id, peer_id)

      _ ->
        false
    end
  end

  def allowed_participant?(_, _), do: false

  @doc "Menghapus chat direct beserta seluruh pesannya (oleh salah satu peserta)."
  def delete_direct(%User{} = actor, direct_chat_id) do
    case Repo.get(DirectChat, direct_chat_id) do
      nil ->
        {:error, :not_found}

      %DirectChat{} = chat ->
        if DirectChat.participant?(chat, actor.id) do
          Repo.transaction(fn ->
            Repo.delete_all(
              from m in SyndicCore.Relay.Message,
                where: m.room_type == "direct" and m.room_id == ^chat.id
            )

            Repo.delete(chat)
          end)

          {:ok, chat}
        else
          {:error, :forbidden}
        end
    end
  end

  # --------------------------------------------------------------------------

  defp find_by_pair(user_id, other_id) do
    Repo.one(
      from d in DirectChat,
        where:
          (d.user_a_id == ^user_id and d.user_b_id == ^other_id) or
            (d.user_a_id == ^other_id and d.user_b_id == ^user_id),
        limit: 1
    )
  end

  defp preload_users(chat), do: Repo.preload(chat, [:user_a, :user_b])
end
