defmodule SyndicCore.Directs do
  @moduledoc """
  Domain chat pribadi (2 orang). Circle hanya untuk chat grup — percakapan
  satu-lawan-satu hidup di tabel `direct_chats` dan TIDAK lagi memakai circles.
  """

  import Ecto.Query
  alias SyndicCore.Repo
  alias SyndicCore.Accounts.User
  alias SyndicCore.Directs.DirectChat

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

      true ->
        existing = find_by_pair(user_id, target_user_id)

        case existing do
          %DirectChat{} = chat ->
            {:ok, preload_users(chat)}

          nil ->
            %DirectChat{}
            |> DirectChat.changeset(%{user_a_id: user_id, user_b_id: target_user_id})
            |> Repo.insert()
            |> case do
              {:ok, chat} -> {:ok, preload_users(chat)}
              {:error, %Ecto.Changeset{} = cs} -> {:error, cs}
              {:error, reason} -> {:error, reason}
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
