defmodule SyndicCore.Directs.DirectChat do
  @moduledoc """
  Percakapan 2 orang (bukan circle/grup). Tepat satu baris per pasangan user.
  """

  use Ecto.Schema
  import Ecto.Changeset

  @primary_key {:id, :binary_id, autogenerate: true}
  @foreign_key_type :binary_id

  schema "direct_chats" do
    belongs_to :user_a, SyndicCore.Accounts.User
    belongs_to :user_b, SyndicCore.Accounts.User

    timestamps(type: :utc_datetime_usec)
  end

  def changeset(direct_chat, attrs) do
    direct_chat
    |> cast(attrs, [:user_a_id, :user_b_id])
    |> validate_required([:user_a_id, :user_b_id])
    |> unique_constraint(:id)
    |> unique_constraint([:user_a_id, :user_b_id], name: :direct_chats_pair_idx)
  end

  @doc "ID pengguna lawan bicara dalam chat ini."
  def peer_id(%__MODULE__{user_a_id: user_a_id, user_b_id: user_b_id}, user_id) do
    cond do
      user_id == user_a_id -> user_b_id
      user_id == user_b_id -> user_a_id
      true -> nil
    end
  end

  @doc "True bila `user_id` adalah salah satu dari dua peserta."
  def participant?(%__MODULE__{user_a_id: user_a_id, user_b_id: user_b_id}, user_id) do
    user_id == user_a_id or user_id == user_b_id
  end
end
