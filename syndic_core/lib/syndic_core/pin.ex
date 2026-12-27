defmodule SyndicCore.Pin do
  @moduledoc """
  PIN networking: lookup PIN, request contact, accept contact, list accepted contacts, delete contact, block contact.
  """

  import Ecto.Query
  alias Ecto.Multi
  alias SyndicCore.Repo
  alias SyndicCore.Accounts
  alias SyndicCore.Accounts.User
  alias SyndicCore.Directs.DirectChat
  alias SyndicCore.Events.{Outbox, Types}
  alias SyndicCore.Pin.Contact

  def lookup_pin(%User{} = actor, pin) when is_binary(pin) do
    normalized = pin |> String.trim() |> String.upcase()
    target = Accounts.get_user_by_pin(normalized)

    Multi.new()
    |> Outbox.append(:pin_lookup, %{
      event_type: Types.pin_lookup(),
      aggregate_type: "pin",
      aggregate_id: normalized,
      actor_id: actor.id,
      payload: %{
        actor_id: actor.id,
        queried_pin: normalized,
        found: not is_nil(target)
      }
    })
    |> Repo.transaction()

    Outbox.notify_relay()

    case target do
      nil -> {:error, :not_found}
      user -> {:ok, user}
    end
  end

  def request_contact(%User{} = requester, target_pin) when is_binary(target_pin) do
    case Accounts.get_user_by_pin(target_pin) do
      nil ->
        {:error, :not_found}

      %User{id: recipient_id} when recipient_id == requester.id ->
        {:error, :cannot_add_self}

      %User{} = recipient ->
        existing =
          from(c in Contact,
            where:
              (c.requester_id == ^requester.id and c.recipient_id == ^recipient.id) or
                (c.requester_id == ^recipient.id and c.recipient_id == ^requester.id)
          )
          |> Repo.one()

        cond do
          existing && existing.status == "blocked" ->
            {:error, :blocked}

          existing ->
            result =
              Multi.new()
              |> Multi.update(
                :contact,
                Contact.changeset(existing, %{
                  requester_id: requester.id,
                  recipient_id: recipient.id,
                  status: "pending",
                  accepted_at: nil
                })
              )
              |> Repo.transaction()

            case result do
              {:ok, %{contact: contact}} ->
                Outbox.notify_relay()
                {:ok, contact}

              {:error, _step, reason, _} ->
                {:error, reason}
            end

          true ->
            result =
              Multi.new()
              |> Multi.insert(
                :contact,
                Contact.changeset(%Contact{}, %{
                  requester_id: requester.id,
                  recipient_id: recipient.id,
                  status: "pending"
                })
              )
              |> Outbox.append(:contact_requested, fn %{contact: contact} ->
                %{
                  event_type: Types.contact_requested(),
                  aggregate_type: "contact",
                  aggregate_id: contact.id,
                  actor_id: requester.id,
                  payload: %{
                    contact_id: contact.id,
                    requester_id: requester.id,
                    recipient_id: recipient.id
                  }
                }
              end)
              |> Repo.transaction()

            case result do
              {:ok, %{contact: contact}} ->
                Outbox.notify_relay()
                {:ok, contact}

              {:error, :contact, changeset, _} ->
                {:error, changeset}

              {:error, _step, reason, _} ->
                {:error, reason}
            end
        end
    end
  end

  def accept_contact(%User{} = recipient, contact_id) do
    case Repo.get(Contact, contact_id) do
      nil ->
        {:error, :not_found}

      %Contact{recipient_id: recipient_id} when recipient_id != recipient.id ->
        {:error, :forbidden}

      %Contact{} = contact ->
        now = DateTime.utc_now()

        result =
          Multi.new()
          |> Multi.update(
            :contact,
            Contact.changeset(contact, %{status: "accepted", accepted_at: now})
          )
          |> Outbox.append(:contact_accepted, fn %{contact: updated} ->
            %{
              event_type: Types.contact_accepted(),
              aggregate_type: "contact",
              aggregate_id: updated.id,
              actor_id: recipient.id,
              payload: %{
                contact_id: updated.id,
                requester_id: updated.requester_id,
                recipient_id: updated.recipient_id
              }
            }
          end)
          |> Repo.transaction()

        case result do
          {:ok, %{contact: updated}} ->
            Outbox.notify_relay()
            {:ok, updated}

          {:error, _step, reason, _} ->
            {:error, reason}
        end
    end
  end

  def find_contact(%User{id: actor_id}, id_or_peer_id) do
    from(c in Contact,
      where:
        c.id == ^id_or_peer_id or
          (c.requester_id == ^actor_id and c.recipient_id == ^id_or_peer_id) or
          (c.recipient_id == ^actor_id and c.requester_id == ^id_or_peer_id),
      limit: 1
    )
    |> Repo.one()
  end

  def delete_contact(%User{} = actor, id_or_peer_id) do
    case find_contact(actor, id_or_peer_id) do
      nil ->
        {:error, :not_found}

      %Contact{} = contact ->
        peer_id =
          if contact.requester_id == actor.id,
            do: contact.recipient_id,
            else: contact.requester_id

        case Repo.transaction(fn ->
               direct_ids =
                 from(d in DirectChat,
                   where:
                     (d.user_a_id == ^actor.id and d.user_b_id == ^peer_id) or
                       (d.user_a_id == ^peer_id and d.user_b_id == ^actor.id),
                   select: d.id
                 )
                 |> Repo.all()

               if direct_ids != [] do
                 Repo.delete_all(
                   from(m in SyndicCore.Relay.Message,
                     where: m.room_type == "direct" and m.room_id in ^direct_ids
                   )
                 )

                 Repo.delete_all(from(d in DirectChat, where: d.id in ^direct_ids))
               end

               Repo.delete!(contact)
               contact
             end) do
          {:ok, deleted} -> {:ok, deleted}
          {:error, reason} -> {:error, reason}
        end
    end
  end

  def block_contact(%User{} = actor, id_or_peer_id) do
    case find_contact(actor, id_or_peer_id) do
      nil ->
        {:error, :not_found}

      %Contact{} = contact ->
        result =
          Repo.update(Contact.changeset(contact, %{status: "blocked", blocked_by_id: actor.id}))

        case result do
          {:ok, updated} -> {:ok, updated}
          {:error, cs} -> {:error, cs}
        end
    end
  end

  def unblock_contact(%User{} = actor, id_or_peer_id) do
    case find_contact(actor, id_or_peer_id) do
      nil ->
        {:error, :not_found}

      %Contact{} = contact ->
        if contact.blocked_by_id != actor.id do
          {:error, :forbidden}
        else
          result =
            Repo.update(
              Contact.changeset(contact, %{
                status: "accepted",
                blocked_by_id: nil,
                accepted_at: DateTime.utc_now()
              })
            )

          case result do
            {:ok, updated} -> {:ok, updated}
            {:error, cs} -> {:error, cs}
          end
        end
    end
  end

  def list_contacts(%User{id: user_id}) do
    contacts =
      from(c in Contact,
        where: c.requester_id == ^user_id or c.recipient_id == ^user_id,
        preload: [:requester, :recipient],
        order_by: [desc: c.updated_at]
      )
      |> Repo.all()

    contacts
  end

  def accepted_contact_ids(user_id) do
    from(c in Contact,
      where:
        c.status == "accepted" and (c.requester_id == ^user_id or c.recipient_id == ^user_id),
      select: {c.requester_id, c.recipient_id}
    )
    |> Repo.all()
    |> Enum.map(fn
      {^user_id, other_id} -> other_id
      {other_id, ^user_id} -> other_id
    end)
    |> Enum.uniq()
  end

  def accepted?(user_id, peer_id) when is_binary(user_id) and is_binary(peer_id) do
    Repo.exists?(
      from(c in Contact,
        where:
          c.status == "accepted" and
            ((c.requester_id == ^user_id and c.recipient_id == ^peer_id) or
               (c.requester_id == ^peer_id and c.recipient_id == ^user_id))
      )
    )
  end

  def accepted?(_, _), do: false
end
